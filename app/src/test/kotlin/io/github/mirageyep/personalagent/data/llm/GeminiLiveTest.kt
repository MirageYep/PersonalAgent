package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.gemini.GeminiInteractionsAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Optional checks against Google's Interactions API (PLAN §9.4.21). Skipped unless `PA_LIVE_GEMINI_KEY` is set; never
 * runs in CI. Settles what the docs leave open: raw thoughts and calls go back without a 400, what a call without its
 * thought gets, how a wrong key is answered, and what the model list looks like. Only made-up text is sent.
 */
class GeminiLiveTest {
    private val key: String? = System.getenv("PA_LIVE_GEMINI_KEY")
    private val helium = "gemini-helium"
    private val caps =
        ModelCapabilities(
            vision = true,
            tools = true,
            reasoning = true,
            reasoningEfforts = LlmTestSupport.ALL_EFFORTS,
            canDisableReasoning = false,
            temperature = false
        )
    private val getTime = ToolSpec("get_time", "Current date and time.", """{"type":"object","properties":{}}""")
    private val question = LlmMessage.user("What time is it? Use the tool.")

    @Before
    fun requireKey() = assumeTrue("PA_LIVE_GEMINI_KEY not set", !key.isNullOrBlank())

    private fun adapter() = GeminiInteractionsAdapter(HttpClientFactory.create(debugLogging = false))

    private fun target(apiKey: String? = key) = LlmTestSupport.target(
        LlmTestSupport.provider(ApiFormat.GEMINI_INTERACTIONS).copy(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            authScheme = AuthScheme.X_GOOG_API_KEY
        ),
        LlmTestSupport.model(helium, caps),
        apiKey
    )

    private fun request(vararg messages: LlmMessage, tools: List<ToolSpec> = emptyList()) = ChatRequest(
        helium,
        "Be brief.",
        messages.toList(),
        2_000,
        reasoningEffort = ReasoningEffort.LOW,
        tools = tools,
        replayThinking = true
    )

    private suspend fun ask(request: ChatRequest) = adapter().stream(target(), request).toList()

    /** The reply as the app stores and resends it. */
    private fun assistant(events: List<StreamEvent>, thoughts: Boolean = true) = LlmMessage(
        LlmRole.ASSISTANT,
        events.mapNotNull { e ->
            when (e) {
                is StreamEvent.ThinkingComplete -> LlmPart.Thinking("", null, e.replay).takeIf { thoughts }

                is StreamEvent.TextBlockEnd -> {
                    val text = events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text }
                    LlmPart.Text(text, e.replay)
                }

                is StreamEvent.ToolCallComplete -> LlmPart.ToolCall(e.id, e.name, e.argumentsJson, e.replay)

                else -> null
            }
        }
    )

    private fun results(events: List<StreamEvent>) = LlmMessage(
        LlmRole.TOOL,
        events.filterIsInstance<StreamEvent.ToolCallComplete>().map {
            LlmPart.ToolResult(it.id, "2026-12-21 12:00", false)
        }
    )

    @Test
    fun `a tool round trip and a second turn replay every thought without an error`() = runBlocking {
        val first = ask(request(question, tools = listOf(getTime)))
        assertThat(first.filterIsInstance<StreamEvent.ThinkingComplete>().first().replay!!.json).contains("signature")
        assertThat(first.filterIsInstance<StreamEvent.ToolCallComplete>()).isNotEmpty()
        val second = ask(request(question, assistant(first), results(first), tools = listOf(getTime)))
        val end = second.last() as StreamEvent.Completed
        assertThat(end.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(end.usage!!.reasoningTokens).isNotNull()

        // Without tools in the request, as in a chat whose tools were turned off.
        val next = LlmMessage.user("Thanks. Say that again in French.")
        val third = ask(request(question, assistant(first), results(first), assistant(second), next))
        assertThat((third.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
    }

    @Test
    fun `a call without its thought is accepted or refused as an invalid request`() = runBlocking {
        val first = ask(request(question, tools = listOf(getTime)))
        val bare = request(question, assistant(first, thoughts = false), results(first), tools = listOf(getTime))
        val refusal = runCatching { ask(bare) }.exceptionOrNull()
        println("a call without its thought: ${refusal ?: "accepted"}")
        // The flat resend answers this error, whatever its wording.
        if (refusal != null) assertThat(refusal).isInstanceOf(LlmError.InvalidRequest::class.java)
    }

    @Test
    fun `a wrong key is reported as one`() = runBlocking {
        val error =
            runCatching { adapter().stream(target("sk-test-wrong-key"), request(question)).toList() }
                .exceptionOrNull()
        println("a wrong key: $error")
        assertThat(error).isInstanceOf(LlmError.Unauthorized::class.java)
    }

    @Test
    fun `the model list has the preset's models with their limits`() = runBlocking {
        val models = adapter().listModels(target().provider).associateBy { it.id }
        assertThat(models.keys).containsAtLeast(helium, "gemini-3.5-flash-lite")
        val model = models.getValue(helium)
        assertThat(model.contextWindow to model.maxOutput).isEqualTo(1_048_576 to 65_536)
    }
}
