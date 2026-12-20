package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import org.junit.Test

class ProviderValidatorTest {
    private val valid =
        ProviderDraft(
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            authScheme = AuthScheme.BEARER,
            apiKeyInput = "sk-test-abc123"
        )

    private fun errors(d: ProviderDraft) = ProviderValidator.validate(d)

    @Test
    fun `a complete draft is valid`() {
        assertThat(errors(valid)).isEmpty()
    }

    @Test
    fun `name and url are required, url must be http(s) without credentials`() {
        assertThat(errors(valid.copy(name = " "))).containsEntry(DraftField.NAME, DraftError.REQUIRED)
        assertThat(errors(valid.copy(baseUrl = ""))).containsEntry(DraftField.BASE_URL, DraftError.REQUIRED)
        assertThat(
            errors(valid.copy(baseUrl = "openrouter.ai"))
        ).containsEntry(DraftField.BASE_URL, DraftError.INVALID_URL)
        assertThat(
            errors(valid.copy(baseUrl = "ftp://x.y"))
        ).containsEntry(DraftField.BASE_URL, DraftError.UNSUPPORTED_SCHEME)
        assertThat(
            errors(valid.copy(baseUrl = "https://u:p@x.y"))
        ).containsEntry(DraftField.BASE_URL, DraftError.CREDENTIALS_IN_URL)
    }

    @Test
    fun `https policy - public http needs the opt-in, lan http is fine`() {
        assertThat(
            errors(valid.copy(baseUrl = "http://api.example.com/v1"))
        ).containsEntry(DraftField.BASE_URL, DraftError.INSECURE_HTTP)
        assertThat(errors(valid.copy(baseUrl = "http://api.example.com/v1", allowInsecureHttp = true))).isEmpty()
        assertThat(errors(valid.copy(baseUrl = "http://192.168.1.2:11434/v1"))).isEmpty()
    }

    @Test
    fun `key required unless auth is none or a key is stored`() {
        assertThat(errors(valid.copy(apiKeyInput = ""))).containsEntry(DraftField.API_KEY, DraftError.REQUIRED)
        assertThat(errors(valid.copy(apiKeyInput = "", hasStoredKey = true))).isEmpty()
        assertThat(errors(valid.copy(apiKeyInput = "", hasStoredKey = true, clearStoredKey = true)))
            .containsEntry(DraftField.API_KEY, DraftError.REQUIRED)
        assertThat(errors(valid.copy(apiKeyInput = "", authScheme = AuthScheme.NONE))).isEmpty()
        assertThat(
            errors(valid.copy(apiKeyInput = "sk-test with space"))
        ).containsEntry(DraftField.API_KEY, DraftError.INVALID_KEY)
        assertThat(
            errors(valid.copy(apiKeyInput = "sk-test-ключ"))
        ).containsEntry(DraftField.API_KEY, DraftError.INVALID_KEY)
        assertThat(errors(valid.copy(apiKeyInput = "  sk-test-trimmed  "))).isEmpty()
    }

    @Test
    fun `header token syntax, values, duplicates and reserved names`() {
        fun withHeader(vararg h: HeaderDraft) = errors(valid.copy(headers = h.toList()))[DraftField.HEADERS]
        assertThat(withHeader(HeaderDraft("X-Title", "Cupcake"))).isNull()
        assertThat(withHeader(HeaderDraft("", ""))).isNull() // blank row ignored
        assertThat(withHeader(HeaderDraft("X Title", "v"))).isEqualTo(DraftError.INVALID_HEADER_NAME)
        assertThat(withHeader(HeaderDraft("X-Ü", "v"))).isEqualTo(DraftError.INVALID_HEADER_NAME)
        assertThat(withHeader(HeaderDraft("X-A", "line\nbreak"))).isEqualTo(DraftError.INVALID_HEADER_VALUE)
        assertThat(withHeader(HeaderDraft("X-A", "1"), HeaderDraft("x-a", "2"))).isEqualTo(DraftError.DUPLICATE_HEADER)
        assertThat(withHeader(HeaderDraft("Authorization", "Bearer x"))).isEqualTo(DraftError.RESERVED_HEADER)
        assertThat(withHeader(HeaderDraft("Content-Type", "text/plain"))).isEqualTo(DraftError.RESERVED_HEADER)
        assertThat(withHeader(HeaderDraft("X-Token", "", secret = true))).isEqualTo(DraftError.REQUIRED)
        assertThat(withHeader(HeaderDraft("X-Token", "", secret = true, hasStoredSecret = true))).isNull()
    }

    @Test
    fun `custom auth header needs a valid name`() {
        val custom = valid.copy(authScheme = AuthScheme.CUSTOM_HEADER)
        assertThat(errors(custom)).containsEntry(DraftField.AUTH_HEADER, DraftError.REQUIRED)
        assertThat(
            errors(custom.copy(authHeaderName = "api key"))
        ).containsEntry(DraftField.AUTH_HEADER, DraftError.INVALID_HEADER_NAME)
        assertThat(errors(custom.copy(authHeaderName = "api-key"))).isEmpty()
    }

    @Test
    fun `advanced fields`() {
        assertThat(
            errors(valid.copy(chatPath = "chat/completions"))
        ).containsEntry(DraftField.CHAT_PATH, DraftError.INVALID_PATH)
        assertThat(
            errors(valid.copy(modelsPath = "https://x/models"))
        ).containsEntry(DraftField.MODELS_PATH, DraftError.INVALID_PATH)
        assertThat(
            errors(valid.copy(extraBodyText = "[1,2]"))
        ).containsEntry(DraftField.EXTRA_BODY, DraftError.INVALID_JSON)
        assertThat(errors(valid.copy(extraBodyText = "{\"usage\":{\"include\":true}}"))).isEmpty()
        assertThat(errors(valid.copy(timeoutSecText = "5"))).containsEntry(DraftField.TIMEOUT, DraftError.OUT_OF_RANGE)
        assertThat(
            errors(valid.copy(timeoutSecText = "abc"))
        ).containsEntry(DraftField.TIMEOUT, DraftError.OUT_OF_RANGE)
        val anthropic = valid.copy(apiFormat = ApiFormat.ANTHROPIC_MESSAGES, authScheme = AuthScheme.X_API_KEY)
        assertThat(
            errors(anthropic.copy(anthropicVersion = "latest"))
        ).containsEntry(DraftField.ANTHROPIC_VERSION, DraftError.INVALID_VERSION)
        // Paths only matter for the OpenAI format.
        assertThat(errors(anthropic.copy(chatPath = "x"))).isEmpty()
    }

    @Test
    fun `saving keeps secret header values out of the provider row`() {
        val d =
            valid.copy(
                headers = listOf(
                    HeaderDraft("X-Title", "Cupcake"),
                    HeaderDraft("X-Token", "sk-test-hdr", secret = true)
                ),
                extraBodyText = "{\"usage\":{\"include\":true}}",
                timeoutSecText = "120",
                baseUrl = "https://openrouter.ai/api/v1/"
            )
        val p = ProviderValidator.toProvider(d, "id", 3, 1, 2)
        assertThat(p.baseUrl).isEqualTo("https://openrouter.ai/api/v1")
        assertThat(
            p.headers
        ).containsExactly(HeaderSpec("X-Title", "Cupcake", false), HeaderSpec("X-Token", null, true)).inOrder()
        assertThat(p.extraBody.toString()).isEqualTo("{\"usage\":{\"include\":true}}")
        assertThat(p.options.streamIdleTimeoutSec).isEqualTo(120)
        assertThat(p.hasApiKey).isTrue()
        val secrets = ProviderValidator.secretChanges(d)
        assertThat(secrets.apiKey).isEqualTo("sk-test-abc123")
        assertThat(secrets.headers).containsExactly("X-Token", "sk-test-hdr")
    }

    @Test
    fun `secret changes - clearing the key, switching to no auth, un-secreting a header`() {
        assertThat(
            ProviderValidator.secretChanges(
                valid.copy(apiKeyInput = "", hasStoredKey = true, clearStoredKey = true)
            ).clearApiKey
        ).isTrue()
        assertThat(
            ProviderValidator.secretChanges(valid.copy(authScheme = AuthScheme.NONE)).let {
                it.clearApiKey &&
                    it.apiKey == null
            }
        ).isTrue()
        val unsecret = valid.copy(
            headers = listOf(HeaderDraft("X-Token", "plain", secret = false, hasStoredSecret = true))
        )
        assertThat(ProviderValidator.secretChanges(unsecret).headers).containsExactly("X-Token", null)
    }

    @Test
    fun `drafts from presets and saved providers`() {
        val preset =
            ProviderPreset(
                id = "openrouter",
                name = "OpenRouter",
                category = "aggregator",
                apiFormat = ApiFormat.OPENAI_CHAT,
                baseUrl = "https://openrouter.ai/api/v1",
                auth = PresetAuth(AuthScheme.BEARER),
                options = ProviderOptions(systemRole = "developer"),
                headers = listOf(HeaderSpec("X-Title", "Cupcake"))
            )
        val d = ProviderDraft.fromPreset(preset)
        assertThat(d.presetId).isEqualTo("openrouter")
        assertThat(d.systemRole).isEqualTo("developer")
        assertThat(d.headers.single().value).isEqualTo("Cupcake")
        assertThat(ProviderDraft.custom(ApiFormat.ANTHROPIC_MESSAGES).anthropicVersion).isEqualTo("2023-06-01")

        val saved = ProviderValidator.toProvider(
            d.copy(
                apiKeyInput = "sk-test-1234",
                headers =
                    d.headers + HeaderDraft("X-S", "v", true)
            ),
            "p",
            0,
            0,
            0
        )
        val back = ProviderDraft.fromProvider(saved, keyLast4 = "1234", storedSecretHeaders = setOf("X-S"))
        assertThat(back.apiKeyInput).isEmpty()
        assertThat(back.storedKeyLast4).isEqualTo("1234")
        assertThat(back.headers.last()).isEqualTo(HeaderDraft("X-S", "", secret = true, hasStoredSecret = true))
        assertThat(ProviderValidator.validate(back)).isEmpty()
    }

    @Test
    fun `the prompt caching option survives a save`() {
        listOf(null, true, false).forEach { choice ->
            val saved = ProviderValidator.toProvider(valid.copy(promptCaching = choice), "p", 0, 0, 0)
            assertThat(saved.options.promptCaching).isEqualTo(choice)
            assertThat(ProviderDraft.fromProvider(saved, null, emptySet()).promptCaching).isEqualTo(choice)
        }
    }
}
