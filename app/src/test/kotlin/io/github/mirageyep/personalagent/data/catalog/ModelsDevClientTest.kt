package io.github.mirageyep.personalagent.data.catalog

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.pricing.PriceListResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.net.UnknownHostException
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ModelsDevClientTest {
    private val requests = ArrayList<HttpRequestData>()
    private val today = LocalDate.of(2026, 12, 22)
    private val list = File("src/test/resources/modelsdev/deepseek.json").readText()

    private fun client(answer: suspend MockRequestHandleScope.() -> HttpResponseData) = ModelsDevClient(
        ModelsDevClient.client(
            MockEngine { request ->
                requests += request
                answer()
            }
        ),
        "Cupcake/1.2.3"
    )

    @Test
    fun `a request says which list and nothing else`() = runTest {
        val result = client { respond(list) }.fetch("deepseek", today) as PriceListResult.Ok
        assertThat(result.models).hasSize(4)
        val request = requests.single()
        assertThat(request.method).isEqualTo(HttpMethod.Get)
        assertThat(request.url.toString()).isEqualTo("https://models.dev/experimental/v2.0/providers/deepseek.json")
        assertThat(
            request.headers.entries().associate { it.key to it.value.single() }.filterKeys {
                it !=
                    "Accept-Charset"
            }
        )
            .containsExactly("User-Agent", "Cupcake/1.2.3", "Accept", "application/json")
    }

    @Test
    fun `an answer that is no list is not used, and a redirect is not followed`() = runTest {
        val unusable = PriceListResult.Unusable
        assertThat(client { respond("{}", HttpStatusCode.NotFound) }.fetch("x", today)).isEqualTo(unusable)
        assertThat(client { respond(list, HttpStatusCode.InternalServerError) }.fetch("x", today)).isEqualTo(unusable)
        assertThat(client { respond("<html>") }.fetch("x", today)).isEqualTo(unusable)
        assertThat(
            client {
                respond(list + " ".repeat(ModelsDevClient.MAX_BYTES))
            }.fetch("x", today)
        ).isEqualTo(unusable)
        requests.clear()
        val elsewhere = headersOf(HttpHeaders.Location, "https://elsewhere.example/x.json")
        assertThat(client { respond("", HttpStatusCode.Found, elsewhere) }.fetch("x", today)).isEqualTo(unusable)
        assertThat(requests).hasSize(1)
    }

    @Test
    fun `without an answer it is offline, and leaving stops it`() = runTest {
        assertThat(
            client {
                throw UnknownHostException("models.dev")
            }.fetch("x", today)
        ).isEqualTo(PriceListResult.Offline)
        assertThat(client { awaitCancellation() }.fetch("x", today)).isEqualTo(PriceListResult.Offline) // time is up
        val left = async { client { awaitCancellation() }.fetch("x", today) }
        testScheduler.runCurrent()
        left.cancel()
        left.join()
        assertThat(left.isCancelled).isTrue()
    }
}
