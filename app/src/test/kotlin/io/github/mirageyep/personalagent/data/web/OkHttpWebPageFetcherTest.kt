package io.github.mirageyep.personalagent.data.web

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.tools.web.FetchFailure
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchException
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Redirects, limits and errors, with Ktor's mock engine; the guards themselves are in [WebGuardIntegrationTest]. */
class OkHttpWebPageFetcherTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun fetcher(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        OkHttpWebPageFetcher({ false }, "Mozilla/5.0 (Android) Cupcake/test", debugLogging = false) {
            HttpClient(
                MockEngine { request ->
                    requests += request
                    handler(request)
                }
            ) {
                expectSuccess = false
                followRedirects = false
            }
        }

    private fun MockRequestHandleScope.html(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))

    private fun MockRequestHandleScope.redirect(to: String, status: HttpStatusCode = HttpStatusCode.Found) =
        respond("", status, headersOf(HttpHeaders.Location, to))

    @Test
    fun `redirects are followed with GET, and each target is checked`() = runBlocking {
        val f =
            fetcher { r ->
                when (r.url.encodedPath) {
                    "/a" -> redirect("/b?x=1")
                    "/b" -> redirect("https://www.example.com/c", HttpStatusCode.MovedPermanently)
                    else -> html("<p>done</p>")
                }
            }
        val page = f.fetch("https://example.com/a", allowLocal = false)
        assertThat(page.requestedUrl).isEqualTo("https://example.com/a")
        assertThat(page.finalUrl).isEqualTo("https://www.example.com/c")
        assertThat(page.status).isEqualTo(200)
        assertThat(String(page.bytes)).isEqualTo("<p>done</p>")
        assertThat(requests.map { it.url.toString() })
            .containsExactly(
                "https://example.com/a",
                "https://example.com/b?x=1",
                "https://www.example.com/c"
            ).inOrder()
    }

    @Test
    fun `a redirect to a local address or a loop stops`() = runBlocking {
        val local = fetcher { redirect("http://127.0.0.1:8080/admin") }
        val blocked = runCatching { local.fetch("https://example.com/a", false) }.exceptionOrNull() as WebFetchException
        assertThat(blocked.failure).isEqualTo(FetchFailure.BLOCKED_REDIRECT)
        assertThat(blocked.detail).isEqualTo("http://127.0.0.1:8080/admin")
        assertThat(requests).hasSize(1)

        requests.clear()
        val loop = fetcher { redirect("/a") }
        val failure = runCatching { loop.fetch("https://example.com/a", false) }.exceptionOrNull() as WebFetchException
        assertThat(failure.failure).isEqualTo(FetchFailure.TOO_MANY_REDIRECTS)
        assertThat(requests).hasSize(WebPageFetcher.MAX_REDIRECTS + 1)
    }

    @Test
    fun `bodies stop at 2 MB and unreadable types are not read`() = runBlocking {
        val big = ByteArray(WebPageFetcher.MAX_BYTES + 10) { 'a'.code.toByte() }
        val f =
            fetcher { r ->
                when (r.url.encodedPath) {
                    "/big" -> respond(big, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/plain"))
                    else -> respond(ByteArray(100), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
                }
            }
        val page = f.fetch("https://example.com/big", false)
        assertThat(page.truncated).isTrue()
        assertThat(page.bytes.size).isEqualTo(WebPageFetcher.MAX_BYTES)
        val image = f.fetch("https://example.com/cat.png", false)
        assertThat(image.bodySkipped).isTrue()
        assertThat(image.bytes).isEmpty()
    }

    @Test
    fun `only a browser-like user agent, accept and language are sent`() = runBlocking {
        val f = fetcher { html("x") }
        f.fetch("https://example.com/", false)
        val headers = requests.single().headers
        assertThat(headers[HttpHeaders.UserAgent]).isEqualTo("Mozilla/5.0 (Android) Cupcake/test")
        assertThat(headers[HttpHeaders.Accept]).isEqualTo(OkHttpWebPageFetcher.ACCEPT)
        assertThat(headers[HttpHeaders.Cookie]).isNull()
        assertThat(headers[HttpHeaders.Referrer]).isNull()
        assertThat(headers[HttpHeaders.Authorization]).isNull()
        assertThat(OkHttpWebPageFetcher.acceptLanguage(Locale.ENGLISH)).isEqualTo("en")
        assertThat(OkHttpWebPageFetcher.acceptLanguage(Locale.SIMPLIFIED_CHINESE)).isEqualTo("zh-CN,en;q=0.5")
    }

    @Test
    fun `network errors are told apart`() = runBlocking {
        suspend fun failureFor(e: Exception): FetchFailure {
            val f = fetcher { throw e }
            return (
                runCatching {
                    f.fetch("https://example.com/", false)
                }.exceptionOrNull() as WebFetchException
                ).failure
        }
        assertThat(failureFor(UnknownHostException("example.com"))).isEqualTo(FetchFailure.DNS)
        assertThat(failureFor(SSLHandshakeException("bad cert"))).isEqualTo(FetchFailure.TLS)
        assertThat(failureFor(SocketTimeoutException())).isEqualTo(FetchFailure.TIMEOUT)
        assertThat(failureFor(ConnectException("refused"))).isEqualTo(FetchFailure.CONNECT)
        assertThat(failureFor(BlockedAddressException("x", lan = false))).isEqualTo(FetchFailure.BLOCKED_ADDRESS)
        assertThat(failureFor(BlockedAddressException("x", lan = true))).isEqualTo(FetchFailure.LAN_PERMISSION)
    }
}
