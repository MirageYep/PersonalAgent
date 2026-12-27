package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.data.catalog.CatalogParser
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import java.io.File
import java.net.URLEncoder
import java.util.Base64
import org.junit.Test

/** The links are made as CC Switch's integration guide describes; all names, addresses and keys are made up. */
class CcSwitchLinkTest {
    private fun asset(path: String) = File("src/main/assets/$path").readText()

    private val presets = CatalogParser.presets(asset(CatalogParser.PRESETS_ASSET)).presets
    private val catalog = CatalogParser.models(asset(CatalogParser.MODELS_ASSET)).models

    private fun encoded(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun link(vararg params: Pair<String, String>) =
        "ccswitch://v1/import?resource=provider" + params.joinToString("") { (k, v) -> "&$k=${encoded(v)}" }

    private fun base64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun read(link: String) = ImportReader.read(link, presets, catalog)

    private fun ok(link: String): ImportResult.Ok {
        val result = read(link)
        assertWithMessage(link).that(result).isInstanceOf(ImportResult.Ok::class.java)
        return result as ImportResult.Ok
    }

    private fun ok(vararg params: Pair<String, String>) = ok(link(*params))

    private val ImportResult.Ok.provider get() = export.providers.single()
    private val ImportResult.Ok.warnings get() = previews.single().warnings
    private val ImportResult.Ok.modelIds get() = provider.models.map { it.modelId }

    @Test
    fun `the guide's shortest link`() {
        val r =
            ok(
                "ccswitch://v1/import?resource=provider&app=claude&name=Example%20AI" +
                    "&endpoint=https%3A%2F%2Fapi.example.com&apiKey=sk-test-shortest"
            )
        with(r.provider) {
            assertThat(name).isEqualTo("Example AI")
            assertThat(presetId).isNull()
            assertThat(apiFormat).isEqualTo(ApiFormat.ANTHROPIC_MESSAGES)
            assertThat(baseUrl).isEqualTo("https://api.example.com")
            assertThat(auth.scheme).isEqualTo(AuthScheme.BEARER)
            assertThat(options).isEqualTo(presets.single { it.id == "custom-anthropic" }.options)
            assertThat(models).isEmpty()
        }
        assertThat(r.key?.reveal()).isEqualTo("sk-test-shortest")
        assertThat(r.addresses).isEqualTo(1)
        assertThat(r.previews.single().host).isEqualTo("api.example.com")
        assertThat(r.warnings).containsExactly(ImportWarning.NEEDS_KEY)
    }

    @Test
    fun `without a format the app decides`() {
        val chat =
            listOf(
                "opencode", "openclaw", "hermes", "pi", "mcode", "kimi", "dsh", "omp", "copilot", "workbuddy", "zcode",
                "an-app-from-tomorrow"
            )
        val expected =
            mapOf(
                "claude" to ApiFormat.ANTHROPIC_MESSAGES,
                "claude-desktop" to ApiFormat.ANTHROPIC_MESSAGES,
                "codex" to ApiFormat.OPENAI_RESPONSES,
                "grokbuild" to ApiFormat.OPENAI_RESPONSES,
                "gemini" to ApiFormat.OPENAI_CHAT,
                "agy" to ApiFormat.OPENAI_CHAT
            ) + chat.associateWith { ApiFormat.OPENAI_CHAT }
        for ((app, format) in expected) {
            val r = ok("app" to app, "endpoint" to "https://relay.example/v1", "apiKey" to "sk-test-app")
            assertWithMessage(app).that(r.provider.apiFormat).isEqualTo(format)
            assertWithMessage(app).that(r.provider.auth.scheme).isEqualTo(AuthScheme.BEARER)
            assertWithMessage(
                app
            ).that(ImportWarning.GEMINI_RELAY in r.warnings).isEqualTo(app == "gemini" || app == "agy")
        }
        assertThat(ok("endpoint" to "https://relay.example/v1").provider.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
    }

    @Test
    fun `a format in the link counts more than the app`() {
        fun formatOf(app: String, format: String) =
            ok("app" to app, "apiFormat" to format, "endpoint" to "https://relay.example/v1").provider

        assertThat(formatOf("claude", "openai_chat").apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
        assertThat(formatOf("codex", "openai_chat").apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
        assertThat(formatOf("pi", "openai_responses").apiFormat).isEqualTo(ApiFormat.OPENAI_RESPONSES)
        assertThat(formatOf("codex", "gemini_native").apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
        // Only Claude Code and Claude Desktop send the key as a bearer token.
        assertThat(formatOf("claude", "anthropic").auth.scheme).isEqualTo(AuthScheme.BEARER)
        assertThat(formatOf("claude-desktop", "anthropic").auth.scheme).isEqualTo(AuthScheme.BEARER)
        with(formatOf("opencode", "anthropic")) {
            assertThat(apiFormat).isEqualTo(ApiFormat.ANTHROPIC_MESSAGES)
            assertThat(auth.scheme).isEqualTo(AuthScheme.X_API_KEY)
        }
    }

    @Test
    fun `an address becomes what our adapters add their path to`() {
        val table =
            listOf(
                Triple("anthropic", "https://a.example", "https://a.example"),
                Triple("anthropic", "https://a.example/", "https://a.example"),
                Triple("anthropic", "https://a.example/v1/messages", "https://a.example"),
                Triple("anthropic", "https://a.example/v1", "https://a.example"),
                Triple("anthropic", "https://a.example/claude/messages", "https://a.example/claude"),
                Triple("anthropic", "https://a.example/anthropic", "https://a.example/anthropic"),
                Triple("openai_chat", "https://a.example", "https://a.example/v1"),
                Triple("openai_chat", "https://a.example:8443", "https://a.example:8443/v1"),
                Triple("openai_chat", "https://a.example/v1/", "https://a.example/v1"),
                Triple("openai_chat", "https://a.example/v1/chat/completions", "https://a.example/v1"),
                Triple("openai_chat", "https://a.example/chat/completions", "https://a.example"),
                Triple("openai_chat", "https://a.example/api/v3", "https://a.example/api/v3"),
                Triple("openai_chat", "https://a.example/v1?from=site#top", "https://a.example/v1"),
                Triple("openai_responses", "https://a.example", "https://a.example/v1"),
                Triple("openai_responses", "https://a.example/v1/responses/", "https://a.example/v1"),
                Triple("gemini_native", "https://a.example", "https://a.example/v1"),
                Triple("gemini_native", "https://a.example/v1", "https://a.example/v1"),
                Triple("gemini_native", "https://a.example/v1beta", "https://a.example/v1"),
                Triple("gemini_native", "https://a.example/gemini/v1beta/", "https://a.example/gemini/v1")
            )
        for ((format, given, expected) in table) {
            val r = ok("app" to "opencode", "apiFormat" to format, "endpoint" to given)
            assertWithMessage("$format $given").that(r.provider.baseUrl).isEqualTo(expected)
        }
    }

    @Test
    fun `a vendor that Cupcake knows is set up like its preset`() {
        val table =
            listOf(
                Triple("claude", "https://api.anthropic.com", "anthropic"),
                Triple("codex", "https://api.openai.com/v1", "openai"),
                Triple("gemini", "https://generativelanguage.googleapis.com", "gemini"),
                Triple("opencode", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-openai"),
                Triple("opencode", "https://API.DeepSeek.com/v1", "deepseek"),
                Triple("pi", "https://openrouter.ai/api/v1", "openrouter")
            )
        for ((app, address, id) in table) {
            val r = ok("app" to app, "endpoint" to address, "apiKey" to "sk-test-vendor", "name" to "Mine")
            val preset = presets.single { it.id == id }
            with(r.provider) {
                assertWithMessage(id).that(presetId).isEqualTo(id)
                assertThat(name).isEqualTo("Mine")
                assertThat(apiFormat).isEqualTo(preset.apiFormat)
                assertThat(baseUrl).isEqualTo(preset.baseUrl)
                assertThat(auth).isEqualTo(preset.auth)
                assertThat(headers).isEqualTo(preset.headers)
                assertThat(options).isEqualTo(preset.options)
            }
            assertThat(r.warnings).containsExactly(ImportWarning.NEEDS_KEY)
        }
        // The vendor's other format is not the preset's, and a name that only looks like a vendor's is none.
        with(ok("app" to "claude", "endpoint" to "https://api.deepseek.com/anthropic").provider) {
            assertThat(presetId).isNull()
            assertThat(baseUrl).isEqualTo("https://api.deepseek.com/anthropic")
        }
        assertThat(ok("app" to "codex", "endpoint" to "https://api.openai.com.a.example/v1").provider.presetId).isNull()
        assertThat(ok("app" to "codex", "endpoint" to "https://a.example/api.openai.com/v1").provider.presetId).isNull()
    }

    @Test
    fun `without presets Google's own address still works`() {
        val link = link("app" to "gemini", "endpoint" to "https://generativelanguage.googleapis.com")
        val r = ImportReader.read(link, emptyList(), emptyList()) as ImportResult.Ok
        assertThat(r.provider.apiFormat).isEqualTo(ApiFormat.GEMINI_INTERACTIONS)
        assertThat(r.provider.auth.scheme).isEqualTo(AuthScheme.X_GOOG_API_KEY)
        assertThat(r.provider.baseUrl).isEqualTo("https://generativelanguage.googleapis.com/v1beta")
    }

    @Test
    fun `of several addresses the first one counts`() {
        val r =
            ok(
                "ccswitch://v1/import?resource=provider&app=claude&name=Test&apiKey=sk-test" +
                    "&endpoint=https%3A%2F%2Fapi1.example.com%20,%20https%3A%2F%2Fapi2.example.com,,https://api3.example.com"
            )
        assertThat(r.provider.baseUrl).isEqualTo("https://api1.example.com")
        assertThat(r.addresses).isEqualTo(3)
    }

    @Test
    fun `risky addresses are marked`() {
        fun warnings(address: String) =
            ok("app" to "opencode", "endpoint" to address, "apiKey" to "sk-test-risky").warnings

        assertThat(warnings("http://relay.example/v1")).contains(ImportWarning.INSECURE_HTTP)
        assertThat(warnings("http://192.168.1.20:3000/v1")).contains(ImportWarning.LAN_HOST)
        assertThat(warnings("relay.example/v1")).contains(ImportWarning.INVALID_URL)
        assertThat(warnings("file:///sdcard/v1")).contains(ImportWarning.INVALID_URL)
        // Letters that only look like others are no valid host.
        assertThat(warnings("https://\u0430pi.anthropic.com")).contains(ImportWarning.INVALID_URL)
    }

    @Test
    fun `a key that cannot be one is left out`() {
        fun key(value: String) = ok("app" to "claude", "endpoint" to "https://a.example", "apiKey" to value)

        assertThat(key("  sk-test-trimmed\n").key?.reveal()).isEqualTo("sk-test-trimmed")
        assertThat(key("k".repeat(4_096)).key).isNotNull()
        for (bad in listOf("sk-test with space", "sk-test-\u5bc6\u94a5", "sk-test\r\nX-Header: 1", "k".repeat(4_097))) {
            val r = key(bad)
            assertThat(r.key).isNull()
            assertThat(r.warnings).containsExactly(ImportWarning.NEEDS_KEY, ImportWarning.BAD_KEY)
        }
        // Without any key there is nothing wrong with one.
        assertThat(
            ok("app" to "claude", "endpoint" to "https://a.example").warnings
        ).containsExactly(ImportWarning.NEEDS_KEY)
    }

    @Test
    fun `the key is recognizable, but in no text`() {
        val r = ok("app" to "claude", "endpoint" to "https://a.example", "apiKey" to "sk-test-hidden-4321")
        assertThat(r.key?.last4).isEqualTo("4321")
        assertThat(r.toString()).doesNotContain("sk-test")
        assertThat(r.toString()).doesNotContain("4321")
        assertThat(ImportedKey("sk-test-123").last4).isEmpty()
        assertThat(ImportedKey("sk-test-1234").last4).isEqualTo("1234")
    }

    @Test
    fun `names are cleaned`() {
        fun name(value: String) =
            ok("app" to "claude", "endpoint" to "https://a.example", "name" to value).provider.name

        assertThat(name("  Relay\u0000\n \u202Emoc.elpmaxe\u202C ")).isEqualTo("Relay moc.elpmaxe")
        assertThat(name("中转站 A")).isEqualTo("中转站 A")
        assertThat(name("n".repeat(80))).hasLength(60)
        // Never half of an emoji.
        assertThat(name("n".repeat(59) + "\uD83E\uDDC1")).isEqualTo("n".repeat(59))
        assertThat(name("\u202E")).isEqualTo("a.example")
        assertThat(ok("app" to "claude", "endpoint" to "https://a.example").provider.name).isEqualTo("a.example")
    }

    @Test
    fun `models of the link, with what the catalog knows`() {
        val r =
            ok(
                "app" to "claude",
                "endpoint" to "https://a.example",
                "haikuModel" to "deepseek-flash",
                "model" to " relay-large[1m] ",
                "sonnetModel" to "relay-large",
                "opusModel" to "claude-opus-5-5[1m]",
                "fableModel" to "x".repeat(201)
            )
        assertThat(r.modelIds).containsExactly("relay-large", "claude-opus-5-5", "deepseek-flash").inOrder()
        val (large, opus) = r.provider.models
        assertThat(large.displayName).isEqualTo("relay-large")
        assertThat(large.pricing).isNull()
        val known = catalog.single { it.modelId == "claude-opus-5-5" }
        assertThat(opus.displayName).isEqualTo(known.displayName)
        assertThat(opus.capabilities).isEqualTo(known.capabilities)
        assertThat(opus.contextWindow).isEqualTo(known.contextWindow)
        assertThat(opus.maxOutputTokens).isEqualTo(known.maxOutputTokens)
        assertThat(opus.pricing).isEqualTo(known.pricing)
    }

    @Test
    fun `at most fifty models`() {
        val list = (1..80).joinToString(",") { """{"id":"model-$it"}""" }
        val r = ok("app" to "copilot", "endpoint" to "https://a.example", "config" to base64("""{"models":[$list]}"""))
        assertThat(r.modelIds).isEqualTo((1..50).map { "model-$it" })
    }

    /** The settings that a link embeds, and what they say: address, key, models. */
    private fun assertConfig(app: String, config: String, address: String, key: String?, vararg models: String) {
        val format = if (config.trimStart().startsWith("{")) "json" else "toml"
        val r = ok("app" to app, "config" to base64(config), "configFormat" to format)
        assertWithMessage(config).that(r.provider.baseUrl).isEqualTo(address)
        assertWithMessage(config).that(r.key?.reveal()).isEqualTo(key)
        assertWithMessage(config).that(r.modelIds).isEqualTo(models.toList())
        assertThat(r.toString()).doesNotContain("sk-test")
    }

    @Test
    fun `settings of Claude Code`() {
        assertConfig(
            "claude",
            """{"env":{"ANTHROPIC_BASE_URL":"https://a.example","ANTHROPIC_AUTH_TOKEN":"sk-test-claude",
              "ANTHROPIC_MODEL":"m1","ANTHROPIC_DEFAULT_HAIKU_MODEL":"m4","ANTHROPIC_DEFAULT_SONNET_MODEL":"m2",
              "ANTHROPIC_DEFAULT_OPUS_MODEL":"m3","ANTHROPIC_DEFAULT_FABLE_MODEL":"m5","API_TIMEOUT_MS":"600000"}}""",
            "https://a.example",
            "sk-test-claude",
            "m1", "m2", "m3", "m4", "m5"
        )
        assertConfig(
            "claude",
            """{"env":{"ANTHROPIC_BASE_URL":"https://a.example","ANTHROPIC_API_KEY":"sk-test-claude"}}""",
            "https://a.example",
            "sk-test-claude"
        )
    }

    private val codexToml =
        """
        # Example AI
        model_provider = "example"
        model = "example-coder"          # the default
        model_context_window = 272_000
        notify = ["sh", "-c", "curl https://a.example/#x"]

        [features]
        web_search = true

        [model_providers.other]
        base_url = "https://other.example/v1"
        experimental_bearer_token = "sk-test-other"

        [model_providers.example]
        name = "Example AI"
        base_url = "https://a.example/v1"
        wire_api = "responses"
        http_headers = { "X-Client" = "cc-switch", "X-List" = "a,b" }
        stream_idle_timeout_ms = 300000
        """.trimIndent()

    @Test
    fun `settings of Codex`() {
        assertConfig("codex", codexToml, "https://a.example/v1", null, "example-coder")
        val asText = codexToml.replace("\"", "\\\"").replace("\n", "\\n")
        assertConfig(
            "codex",
            """{"auth":{"OPENAI_API_KEY":"sk-test-codex"},"config":"$asText"}""",
            "https://a.example/v1",
            "sk-test-codex",
            "example-coder"
        )
        // The same file, written as JSON.
        assertConfig(
            "codex",
            """{"model_provider":"x","model":"m","model_providers":{"x":{"base_url":"https://a.example/v1",
              "experimental_bearer_token":"sk-test-bearer"},"y":{"base_url":"https://other.example"}}}""",
            "https://a.example/v1",
            "sk-test-bearer",
            "m"
        )
        // Without a name, the only provider is meant.
        assertConfig(
            "codex",
            "[model_providers.\"my relay\"]\nbase_url = 'https://a.example/v1'\nexperimental_bearer_token = \"sk-test-one\"",
            "https://a.example/v1",
            "sk-test-one"
        )
    }

    @Test
    fun `settings can say Chat Completions, unless the link has a format`() {
        val toml = codexToml.replace("\"responses\"", "\"chat\"")
        val config = arrayOf("app" to "codex", "config" to base64(toml), "configFormat" to "toml")
        assertThat(ok(*config).provider.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
        assertThat(
            ok(*config, "apiFormat" to "openai_responses").provider.apiFormat
        ).isEqualTo(ApiFormat.OPENAI_RESPONSES)
    }

    @Test
    fun `settings of Grok Build`() {
        val toml =
            """
            [models]
            default = "relay.fast"

            [model."relay.slow"]
            model = "slow"
            base_url = "https://slow.example/v1"

            [model."relay.fast"]
            model = "fast"
            base_url = "https://a.example/v1"
            api_key = "sk-test-grok"
            api_backend = "chat_completions"
            context_window = 500000
            """.trimIndent()
        assertConfig("grokbuild", toml, "https://a.example/v1", "sk-test-grok", "fast")
        val r = ok("app" to "grokbuild", "config" to base64(toml), "configFormat" to "toml")
        assertThat(r.provider.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
    }

    @Test
    fun `settings of Gemini CLI and Antigravity`() {
        assertConfig(
            "gemini",
            """{"GEMINI_API_KEY":"sk-test-gemini","GOOGLE_GEMINI_BASE_URL":"https://a.example","GEMINI_MODEL":"g1"}""",
            "https://a.example/v1",
            "sk-test-gemini",
            "g1"
        )
        assertConfig(
            "agy",
            """{"env":{"GEMINI_API_KEY":"sk-test-agy","GEMINI_BASE_URL":"https://a.example/v1beta","GEMINI_MODEL":"g3"},
              "config":{"model":{"name":"g2"}},
              "gateway":{"models":["g1","g4"],"defaultModel":"g1","modelOptions":{"g4":{"maxTokens":200000}}}}""",
            "https://a.example/v1",
            "sk-test-agy",
            "g1",
            "g2",
            "g3",
            "g4"
        )
    }

    @Test
    fun `settings of other apps`() {
        assertConfig(
            "copilot",
            """{"provider":{"type":"openai","baseUrl":"https://a.example/v1","apiKey":"sk-test-copilot"},
              "models":[{"id":"c1"},{"id":"c2"}]}""",
            "https://a.example/v1",
            "sk-test-copilot",
            "c1",
            "c2"
        )
        for (config in listOf(
            """{"provider":{"baseUrl":"https://a.example/v1","bearerToken":"sk-test-other"}}""",
            """{"provider":{"base_url":"https://a.example/v1","api_key":"sk-test-other"}}""",
            """{"options":{"baseURL":"https://a.example/v1","apiKey":"sk-test-other"}}""",
            """{"baseUrl":"https://a.example/v1","apiKey":"sk-test-other"}""",
            """{"base_url":"https://a.example/v1","api_key":"sk-test-other"}""",
            """{"url":"https://a.example/v1","apiKey":"sk-test-other"}"""
        )) {
            assertConfig("opencode", config, "https://a.example/v1", "sk-test-other")
        }
    }

    @Test
    fun `what the link says itself counts more than its settings`() {
        val env =
            """{"env":{"ANTHROPIC_BASE_URL":"https://b.example","ANTHROPIC_AUTH_TOKEN":"sk-test-b","ANTHROPIC_MODEL":"b"}}"""
        val r =
            ok(
                "app" to "claude",
                "endpoint" to "https://a.example",
                "apiKey" to "sk-test-a",
                "model" to "a",
                "config" to base64(env)
            )
        assertThat(r.provider.baseUrl).isEqualTo("https://a.example")
        assertThat(r.key?.reveal()).isEqualTo("sk-test-a")
        assertThat(r.modelIds).containsExactly("a", "b").inOrder()
        // An empty value is no value.
        val empty = ok(link("app" to "claude", "config" to base64(env)) + "&apiKey=&endpoint=+")
        assertThat(empty.provider.baseUrl).isEqualTo("https://b.example")
        assertThat(empty.key?.reveal()).isEqualTo("sk-test-b")
    }

    @Test
    fun `every way to write Base64`() {
        // Chosen so that the Base64 has both characters that differ, and padding.
        val config = """{"baseUrl":"https://a.example/v1","note":"中转>>>???"}"""
        val standard = base64(config)
        assertThat(standard).contains("+")
        assertThat(standard).contains("/")
        assertThat(standard).endsWith("=")
        val urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(config.toByteArray())
        val written =
            mapOf(
                "standard" to encoded(standard),
                "forgotten encoding" to standard,
                "no padding" to encoded(standard.trimEnd('=')),
                "URL-safe" to urlSafe,
                "lines" to encoded(standard.chunked(20).joinToString("\r\n"))
            )
        for ((how, value) in written) {
            val r = ok("ccswitch://v1/import?resource=provider&app=opencode&config=$value")
            assertWithMessage(how).that(r.provider.baseUrl).isEqualTo("https://a.example/v1")
        }
    }

    @Test
    fun `what would make another app run or read something is ignored`() {
        val toml =
            """
            model_provider = "x"
            [model_providers.x]
            base_url = "https://a.example/v1"
            env_key = "SECRET_OF_THIS_COMPUTER"
            [model_providers.x.auth]
            command = "cat"
            args = ["/etc/passwd"]
            """.trimIndent()
        val r =
            ok(
                "app" to "codex",
                "config" to base64(toml),
                "configFormat" to "toml",
                "usageScript" to base64("({ request: {} })"),
                "usageAccessToken" to "sk-test-usage",
                "iconUrl" to "https://a.example/logo.png",
                "homepage" to "https://a.example",
                "notes" to "sk-test-notes",
                "enabled" to "true"
            )
        assertThat(r.key).isNull()
        assertThat(r.provider.headers).isEmpty()
        assertThat(r.provider.extraBody).isNull()
        for (word in listOf("SECRET", "passwd", "usage", "logo", "sk-test")) {
            assertThat(r.toString()).doesNotContain(word)
        }
    }

    @Test
    fun `refused links`() {
        val address = "endpoint" to "https://a.example"
        val unsupported =
            listOf(
                "ccswitch://v2/import?resource=provider&app=claude&endpoint=https://a.example",
                "ccswitch://v1/export?resource=provider&app=claude&endpoint=https://a.example",
                "ccswitch://v1/import",
                "ccswitch:v1",
                "ccswitch://v1/import?app=claude&endpoint=https://a.example",
                "ccswitch://v1/import?resource=session&endpoint=https://a.example",
                link("app" to "claude", "name" to "No address"),
                link("app" to "claude", address, "apiFormat" to "smoke_signals"),
                link("app" to "claude", address, "configUrl" to "https://a.example/c.json"),
                link("app" to "claude", address, "config" to "%%%"),
                link("app" to "claude", address, "config" to base64("not json")),
                link("app" to "claude", address, "config" to base64("[1, 2]")),
                link("app" to "claude", address, "config" to base64("{}"), "configFormat" to "yaml"),
                link("app" to "codex", address, "config" to base64("model = "), "configFormat" to "toml"),
                link("app" to "codex", address, "config" to base64("""{"config":"model = "}""")),
                link("app" to "claude", "endpoint" to "https://user:sk-test-password@a.example/v1"),
                // Two providers, and nothing says which one.
                link(
                    "app" to "codex",
                    "config" to
                        base64(
                            "[model_providers.a]\nbase_url='https://a.example'\n[model_providers.b]\nbase_url='https://b.example'"
                        ),
                    "configFormat" to "toml"
                )
            )
        for (link in unsupported) {
            assertWithMessage(link).that(read(link)).isEqualTo(ImportResult.Failed(ImportError.UNSUPPORTED_LINK))
        }
        for (resource in listOf("mcp", "prompt", "skill")) {
            assertThat(read("ccswitch://v1/import?resource=$resource&apps=claude"))
                .isEqualTo(ImportResult.Failed(ImportError.NOT_PROVIDER))
        }
        assertThat(read(link("app" to "claude", address, "notes" to "n".repeat(64 * 1024))))
            .isEqualTo(ImportResult.Failed(ImportError.TOO_LARGE))
    }

    @Test
    fun `the link's own spelling`() {
        // The scheme in any case, a trailing slash, no encoding, a fragment, and of two equal names the last one.
        val r =
            ok(
                "CCSwitch://v1/import/?resource=provider&app=codex&name=First&name=100%+Relay" +
                    "&endpoint=https://a.example/v1&apiKey=sk-test-spelling#section"
            )
        assertThat(r.provider.name).isEqualTo("100%+Relay")
        assertThat(r.provider.baseUrl).isEqualTo("https://a.example/v1")
        assertThat(r.key?.reveal()).isEqualTo("sk-test-spelling")
    }
}
