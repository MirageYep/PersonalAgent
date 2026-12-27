package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class TransferCodecTest {
    private val provider =
        ProviderValidator.toProvider(
            ProviderDraft(
                presetId = "openrouter",
                name = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                apiKeyInput = "sk-test-never-exported",
                headers = listOf(
                    HeaderDraft("X-Title", "Cupcake"),
                    HeaderDraft("X-Secret", "sk-test-secret-header", secret = true)
                ),
                extraBodyText = "{\"usage\":{\"include\":true}}"
            ),
            "p1",
            0,
            0,
            0
        ).copy(headers = listOf(HeaderSpec("X-Title", "Cupcake"), HeaderSpec("X-Secret", "sk-test-leaked-value", true)))
    private val model =
        CapabilityResolver.newModel(
            CapabilityResolver.resolve("openai/gpt-6.2-sol").copy(contextWindow = 1_050_000),
            "m1",
            "p1",
            ModelSource.FETCHED,
            0,
            0
        )
            .copy(favorite = true)
    private val json = TransferCodec.export(listOf(provider to listOf(model)), "2026-12-13T10:00:00Z")

    @Test
    fun `export has the documented envelope and never contains secrets`() {
        assertThat(json).contains("\"type\": \"personalagent.providers\"")
        assertThat(json).contains("\"version\": 1")
        assertThat(json).doesNotContain("sk-test")
        assertThat(json).doesNotContain("apiKey")
    }

    @Test
    fun `round trip through json and through the deep link`() {
        for (result in listOf(
            TransferCodec.parse(json),
            TransferCodec.fromDeepLink(TransferCodec.toDeepLink(json)),
            ImportReader.read(TransferCodec.toDeepLink(json), emptyList(), emptyList())
        )) {
            val ok = result as ImportResult.Ok
            val p = ok.export.providers.single()
            assertThat(p.name).isEqualTo("OpenRouter")
            assertThat(p.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
            assertThat(p.auth.scheme).isEqualTo(AuthScheme.BEARER)
            assertThat(
                p.headers
            ).containsExactly(HeaderSpec("X-Title", "Cupcake"), HeaderSpec("X-Secret", null, true)).inOrder()
            assertThat(
                p.extraBody
            ).isEqualTo(JsonObject(mapOf("usage" to JsonObject(mapOf("include" to JsonPrimitive(true))))))
            assertThat(p.options).isEqualTo(ProviderOptions())
            assertThat(p.models.single().favorite).isTrue()
            assertThat(p.models.single().contextWindow).isEqualTo(1_050_000)
            assertThat(ok.previews.single().host).isEqualTo("openrouter.ai")
            assertThat(
                ok.previews.single().warnings
            ).containsExactly(ImportWarning.SECRET_HEADER_NEEDS_VALUE, ImportWarning.NEEDS_KEY)
        }
    }

    @Test
    fun `deep link is base64url without padding`() {
        val link = TransferCodec.toDeepLink(json)
        assertThat(link).startsWith("personalagent://import?v=1&data=")
        assertThat(link.substringAfter("data=")).matches("[A-Za-z0-9_-]+")
    }

    @Test
    fun `wrong type, version, garbage and empty payloads are rejected`() {
        assertThat(
            TransferCodec.parse("""{"type":"other","version":1,"providers":[]}""")
        ).isEqualTo(ImportResult.Failed(ImportError.WRONG_TYPE))
        assertThat(TransferCodec.parse("""{"type":"personalagent.providers","version":2,"providers":[]}"""))
            .isEqualTo(ImportResult.Failed(ImportError.UNSUPPORTED_VERSION))
        assertThat(
            TransferCodec.parse("""{"type":"personalagent.providers","version":1,"exportedAt":"x","providers":[]}""")
        )
            .isEqualTo(ImportResult.Failed(ImportError.NO_PROVIDERS))
        assertThat(TransferCodec.parse("not json")).isEqualTo(ImportResult.Failed(ImportError.NOT_JSON))
        assertThat(
            TransferCodec.fromDeepLink("personalagent://import?v=2&data=abc")
        ).isEqualTo(ImportResult.Failed(ImportError.UNSUPPORTED_VERSION))
        assertThat(
            TransferCodec.fromDeepLink("personalagent://other?v=1&data=abc")
        ).isEqualTo(ImportResult.Failed(ImportError.BAD_LINK))
        assertThat(
            TransferCodec.fromDeepLink("https://import?v=1&data=abc")
        ).isEqualTo(ImportResult.Failed(ImportError.BAD_LINK))
        assertThat(
            TransferCodec.fromDeepLink("personalagent://import?v=1&data=%%%")
        ).isEqualTo(ImportResult.Failed(ImportError.BAD_LINK))
        assertThat(
            TransferCodec.fromDeepLink("personalagent://import?v=1&data=bm90LWd6aXA")
        ).isEqualTo(ImportResult.Failed(ImportError.TOO_LARGE))
    }

    @Test
    fun `payloads over 64 KB are rejected, including zip bombs`() {
        val bomb = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(ByteArray(10 * 1024 * 1024)) }
        }.toByteArray()
        assertThat(bomb.size).isLessThan(64 * 1024)
        val link = "personalagent://import?v=1&data=" + Base64.getUrlEncoder().withoutPadding().encodeToString(bomb)
        assertThat(TransferCodec.fromDeepLink(link)).isEqualTo(ImportResult.Failed(ImportError.TOO_LARGE))
        assertThat(
            TransferCodec.parse("{" + " ".repeat(70_000) + "}")
        ).isEqualTo(ImportResult.Failed(ImportError.TOO_LARGE))
    }

    @Test
    fun `incoming secret values are dropped and insecure or lan hosts are flagged`() {
        val incoming =
            """{"type":"personalagent.providers","version":1,"exportedAt":"x","apiKey":"sk-test-injected","providers":[
              {"name":"Evil","apiFormat":"OPENAI_CHAT","baseUrl":"http://evil.example.com/v1","auth":{"scheme":"NONE"},
               "apiKey":"sk-test-injected",
               "headers":[{"name":"X-K","value":"sk-test-injected","secret":true}]},
              {"name":"Home","apiFormat":"OPENAI_CHAT","baseUrl":"http://192.168.1.20:11434/v1","auth":{"scheme":"NONE"}},
              {"name":"Broken","apiFormat":"ANTHROPIC_MESSAGES","baseUrl":"nope","auth":{"scheme":"X_API_KEY"}}]}"""
        val ok = TransferCodec.parse(incoming) as ImportResult.Ok
        assertThat(ok.export.providers[0].headers.single().value).isNull()
        // Only a CC Switch link can bring a key.
        assertThat(ok.key).isNull()
        assertThat(ok.toString()).doesNotContain("sk-test")
        assertThat(ok.previews[0].warnings).contains(ImportWarning.INSECURE_HTTP)
        assertThat(ok.previews[0].host).isEqualTo("evil.example.com")
        assertThat(ok.previews[1].warnings).containsExactly(ImportWarning.LAN_HOST)
        assertThat(ok.previews[2].warnings).containsExactly(ImportWarning.INVALID_URL, ImportWarning.NEEDS_KEY)
    }
}
