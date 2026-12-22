package io.github.mirageyep.personalagent.data.catalog

import android.util.Log
import io.github.mirageyep.personalagent.domain.pricing.PriceListResult
import io.github.mirageyep.personalagent.domain.pricing.PriceListSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.ConnectionPool
import okhttp3.Interceptor

/**
 * Downloads one vendor's public price list from models.dev (PLAN §9.4.22). It has its own HTTP client: nothing of a
 * provider, not even a key by mistake, can end up in these requests, and the guard of `web_fetch` would refuse names
 * that a VPN answers with private addresses. No redirects, cookies, cache or retries.
 */
class ModelsDevClient(private val client: HttpClient, private val userAgent: String) : PriceListSource {
    override suspend fun fetch(listId: String, today: LocalDate): PriceListResult = try {
        client.prepareGet("$ADDRESS/$listId.json") {
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, "application/json")
        }.execute { response ->
            val text = if (response.status == HttpStatusCode.OK) readCapped(response.bodyAsChannel()) else null
            text?.let { ModelsDevParser.parse(it, today) }?.let(PriceListResult::Ok) ?: PriceListResult.Unusable
        }
    } catch (e: CancellationException) {
        // The user left the page. Otherwise the time was up.
        currentCoroutineContext().ensureActive()
        PriceListResult.Offline
    } catch (e: IOException) {
        PriceListResult.Offline
    }

    /** Null when there is more than [MAX_BYTES]. */
    private suspend fun readCapped(channel: ByteReadChannel): String? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = channel.readAvailable(buffer, 0, buffer.size)
            if (n < 0) return String(out.toByteArray(), Charsets.UTF_8)
            if (out.size() + n > MAX_BYTES) return null
            out.write(buffer, 0, n)
        }
    }

    companion object {
        /** Upstream calls this format experimental. If it goes away, saved prices stay and the page says so. */
        const val ADDRESS = "https://models.dev/experimental/v2.0/providers"
        const val MAX_BYTES = 1024 * 1024
        private const val CONNECT_MS = 10_000L
        private const val SOCKET_MS = 15_000L
        private const val REQUEST_MS = 30_000L
        private const val TAG = "CupcakePrices"

        fun create(userAgent: String, debugLogging: Boolean): ModelsDevClient {
            val engine =
                OkHttp.create {
                    config {
                        followRedirects(false)
                        followSslRedirects(false)
                        retryOnConnectionFailure(false)
                        // Enough for the lists of one update. Later the connection may be dead without a sign.
                        connectionPool(ConnectionPool(1, 5, TimeUnit.SECONDS))
                    }
                    if (debugLogging) addInterceptor(logging())
                }
            return ModelsDevClient(client(engine), userAgent)
        }

        fun client(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = CONNECT_MS
                socketTimeoutMillis = SOCKET_MS
                requestTimeoutMillis = REQUEST_MS
            }
        }

        private fun logging() = Interceptor { chain ->
            val request = chain.request()
            try {
                chain.proceed(request).also { Log.d(TAG, "${request.method} ${request.url} -> ${it.code}") }
            } catch (e: IOException) {
                Log.d(TAG, "${request.method} ${request.url} failed: ${e.javaClass.simpleName}")
                throw e
            }
        }
    }
}
