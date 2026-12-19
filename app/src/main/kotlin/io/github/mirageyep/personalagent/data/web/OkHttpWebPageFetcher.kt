package io.github.mirageyep.personalagent.data.web

import android.util.Log
import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.tools.web.ContentKind
import io.github.mirageyep.personalagent.domain.tools.web.FetchFailure
import io.github.mirageyep.personalagent.domain.tools.web.FetchedPage
import io.github.mirageyep.personalagent.domain.tools.web.UrlRefusal
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchException
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher
import io.github.mirageyep.personalagent.domain.tools.web.WebText
import io.github.mirageyep.personalagent.domain.tools.web.WebUrl
import io.github.mirageyep.personalagent.domain.tools.web.WebUrlRules
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionPool
import okhttp3.Interceptor

/**
 * `web_fetch`'s own HTTP client (PLAN §9.3.4), never the one that talks to providers: guarded DNS and sockets, no
 * cookies, cache, referrer or credentials, redirects followed here so each target is checked again, and at most 2 MB
 * of body.
 */
class OkHttpWebPageFetcher(
    private val lan: LanAccess,
    private val userAgent: String,
    private val debugLogging: Boolean,
    /** For tests: the clients to use (strict, then allowing local addresses). */
    private val clients: ((allowLocal: Boolean) -> HttpClient)? = null
) : WebPageFetcher {
    private val strict by lazy { clients?.invoke(false) ?: create(allowLocal = false) }
    private val withLocal by lazy { clients?.invoke(true) ?: create(allowLocal = true) }

    override suspend fun fetch(url: String, allowLocal: Boolean): FetchedPage = try {
        withTimeout(TOTAL_MS) { follow(url, allowLocal) }
    } catch (e: TimeoutCancellationException) {
        throw WebFetchException(FetchFailure.TIMEOUT)
    }

    private suspend fun follow(url: String, allowLocal: Boolean): FetchedPage {
        var current = url
        var hops = 0
        while (true) {
            when (val hop = request(url, current, allowLocal)) {
                is Hop.Done -> return hop.page

                is Hop.Redirect -> {
                    if (hops++ >= WebPageFetcher.MAX_REDIRECTS) throw WebFetchException(FetchFailure.TOO_MANY_REDIRECTS)
                    val target = resolve(current, hop.location) ?: return hop.page
                    when (val checked = WebUrlRules.check(target, allowLocal)) {
                        is WebUrl.Ok -> current = checked.url

                        is WebUrl.Refused ->
                            if (checked.reason == UrlRefusal.LOCAL) {
                                throw WebFetchException(FetchFailure.BLOCKED_REDIRECT, target)
                            } else {
                                return hop.page
                            }
                    }
                }
            }
        }
    }

    private sealed interface Hop {
        data class Done(val page: FetchedPage) : Hop

        /** [page] is the redirect itself, returned when its target cannot be used. */
        data class Redirect(val location: String, val page: FetchedPage) : Hop
    }

    private suspend fun request(requested: String, url: String, allowLocal: Boolean): Hop = try {
        val client = if (allowLocal) withLocal else strict
        client.prepareGet(url) {
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, ACCEPT)
            header(HttpHeaders.AcceptLanguage, acceptLanguage())
        }.execute { response ->
            val status = response.status.value
            val type = response.headers[HttpHeaders.ContentType]
            val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            fun empty(skipped: Boolean) =
                FetchedPage(requested, url, status, type, ByteArray(0), false, skipped, length)
            val location = response.headers[HttpHeaders.Location]
            if (status in REDIRECTS && location != null) return@execute Hop.Redirect(location, empty(false))
            val kind = WebText.kindOf(type)
            val readable = kind == null || kind == ContentKind.HTML || kind == ContentKind.TEXT
            if (status !in 200..299 || !readable) return@execute Hop.Done(empty(skipped = !readable))
            val (bytes, truncated) = readCapped(response.bodyAsChannel())
            Hop.Done(FetchedPage(requested, url, status, type, bytes, truncated, false, length))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: WebFetchException) {
        throw e
    } catch (e: Exception) {
        throw failure(e)
    }

    private suspend fun readCapped(channel: ByteReadChannel): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (out.size() <= WebPageFetcher.MAX_BYTES) {
            val n = channel.readAvailable(buffer, 0, buffer.size)
            if (n == -1) break
            out.write(buffer, 0, n)
        }
        val all = out.toByteArray()
        return if (all.size > WebPageFetcher.MAX_BYTES) all.copyOf(WebPageFetcher.MAX_BYTES) to true else all to false
    }

    private fun failure(e: Throwable): WebFetchException {
        var t: Throwable? = e
        while (t != null) {
            when (t) {
                is BlockedAddressException ->
                    return WebFetchException(if (t.lan) FetchFailure.LAN_PERMISSION else FetchFailure.BLOCKED_ADDRESS)

                is UnknownHostException -> return WebFetchException(FetchFailure.DNS)

                is SSLException -> return WebFetchException(FetchFailure.TLS)

                is SocketTimeoutException, is HttpRequestTimeoutException, is ConnectTimeoutException ->
                    return WebFetchException(FetchFailure.TIMEOUT)
            }
            t = t.cause
        }
        return WebFetchException(FetchFailure.CONNECT, e.javaClass.simpleName)
    }

    private fun create(allowLocal: Boolean): HttpClient {
        val proxies = ProxyTracker()
        return HttpClient(
            OkHttp.create {
                config {
                    dns(GuardedDns(allowLocal, lan, proxies))
                    socketFactory(GuardedSocketFactory(allowLocal, lan, proxies))
                    proxySelector(proxies)
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                    // No idle connections: Android cuts a background app's sockets, and without retries a dead
                    // pooled connection would fail the next fetch. One page per call gains little from reuse.
                    connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
                }
                if (debugLogging) addInterceptor(logging())
            }
        ) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = CONNECT_MS
                socketTimeoutMillis = SOCKET_MS
                requestTimeoutMillis = REQUEST_MS
            }
        }
    }

    /** Method, address without query, status. */
    private fun logging() = Interceptor { chain ->
        val request = chain.request()
        val url = request.url.newBuilder().query(null).build()
        try {
            chain.proceed(request).also { Log.d(TAG, "${request.method} $url -> ${it.code}") }
        } catch (e: IOException) {
            Log.d(TAG, "${request.method} $url failed: ${e.javaClass.simpleName}")
            throw e
        }
    }

    companion object {
        const val TOTAL_MS = 45_000L
        const val CONNECT_MS = 10_000L
        const val SOCKET_MS = 15_000L
        const val REQUEST_MS = 30_000L
        private const val BUFFER = 8 * 1024
        private const val TAG = "CupcakeWeb"
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        const val ACCEPT = "text/html,application/xhtml+xml,text/plain;q=0.9,application/json;q=0.9,*/*;q=0.5"

        fun acceptLanguage(locale: Locale = Locale.getDefault()): String {
            val tag = locale.toLanguageTag()
            return if (locale.language == "en" || tag.isEmpty() || tag == "und") "en" else "$tag,en;q=0.5"
        }

        fun resolve(base: String, location: String): String? = try {
            URI(base).resolve(URI(location.trim().replace(" ", "%20"))).toString()
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: java.net.URISyntaxException) {
            null
        }
    }
}
