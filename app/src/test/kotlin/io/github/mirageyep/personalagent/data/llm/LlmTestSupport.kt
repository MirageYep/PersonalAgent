package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Shared builders, fixtures and golden-file checks for LLM tests. Keys are fake (`sk-test-`). */
object LlmTestSupport {
    const val FAKE_KEY = "sk-test-0000000000000000"

    val ALL_EFFORTS =
        listOf(
            ReasoningEffort.LOW,
            ReasoningEffort.MEDIUM,
            ReasoningEffort.HIGH,
            ReasoningEffort.XHIGH,
            ReasoningEffort.MAX
        )

    fun provider(
        format: ApiFormat = ApiFormat.ANTHROPIC_MESSAGES,
        baseUrl: String = if (format ==
            ApiFormat.ANTHROPIC_MESSAGES
        ) {
            "https://api.anthropic.com"
        } else {
            "https://api.openai.com/v1"
        },
        auth: AuthScheme = if (format == ApiFormat.ANTHROPIC_MESSAGES) AuthScheme.X_API_KEY else AuthScheme.BEARER,
        options: ProviderOptions = ProviderOptions(),
        headers: List<HeaderSpec> = emptyList(),
        extraBody: JsonObject? = null
    ) = Provider(
        id = "p1",
        name = "Test",
        presetId = null,
        apiFormat = format,
        baseUrl = baseUrl,
        authScheme = auth,
        authHeaderName = null,
        headers = headers,
        options = options,
        extraBody = extraBody,
        enabled = true,
        sortOrder = 0,
        hasApiKey = true,
        lastTest = null,
        createdAt = 0,
        updatedAt = 0
    )

    fun model(
        modelId: String = "claude-sonnet-5-5",
        capabilities: ModelCapabilities = claudeCaps(canDisable = false),
        pricing: ModelPricing? = ModelPricing(2.0, 10.0, 0.1, null)
    ) = ModelConfig(
        id = "m-$modelId",
        providerId = "p1",
        modelId = modelId,
        displayName = modelId,
        capabilities = capabilities,
        contextWindow = 1_000_000,
        maxOutputTokens = 128_000,
        pricing = pricing,
        defaults = GenerationDefaults(),
        favorite = false,
        enabled = true,
        source = ModelSource.PRESET,
        sortOrder = 0,
        createdAt = 0,
        updatedAt = 0
    )

    fun claudeCaps(canDisable: Boolean) = ModelCapabilities(
        vision = true,
        pdf = true,
        tools = true,
        reasoning = true,
        reasoningEfforts = ALL_EFFORTS,
        canDisableReasoning = canDisable,
        temperature = false,
        structuredOutput = true
    )

    fun target(
        provider: Provider = provider(),
        model: ModelConfig = model(),
        key: String? = FAKE_KEY,
        secretHeaders: Map<String, String> = emptyMap()
    ) = ResolvedTarget(ResolvedProvider(provider, key, secretHeaders), model)

    fun fixture(name: String): String = File("src/test/resources/llm/$name").readText()

    fun sseResponder(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { respond(ByteReadChannel(body), status, headersOf("Content-Type", "text/event-stream")) }

    /** MockEngine that records requests and answers with [responder]. */
    class Recorder(responder: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
        val requests = ArrayList<HttpRequestData>()
        val engine =
            MockEngine { request ->
                requests += request
                responder(request)
            }
        val client = HttpClientFactory.create(engine)

        val lastBody: JsonObject
            get() = Json.parseToJsonElement((requests.last().body as TextContent).text) as JsonObject
    }

    private val pretty =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }

    /**
     * Compares [actual] with `src/test/resources/llm/golden/<name>.json` (semantic JSON equality).
     * A missing golden is written and the test fails, so new goldens are always reviewed before they count.
     */
    fun assertGolden(name: String, actual: JsonElement) {
        val file = File("src/test/resources/llm/golden/$name.json")
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(pretty.encodeToString(JsonElement.serializer(), actual) + "\n")
            throw AssertionError("Golden $name was missing and has been written; review it and rerun.")
        }
        val expected = Json.parseToJsonElement(file.readText())
        assertWithMessage("golden $name").that(pretty.encodeToString(JsonElement.serializer(), actual))
            .isEqualTo(pretty.encodeToString(JsonElement.serializer(), expected))
    }
}
