package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Optional checks against OpenAI's Responses API (PLAN §9.4.20). Skipped unless `PA_LIVE_OPENAI_KEY` is set; never
 * runs in CI. Settles the VERIFY items: encrypted reasoning, replay without a 400, search citations, `max` on Sol.
 */
class OpenAiLiveTest {
    private val key: String? = System.getenv("PA_LIVE_OPENAI_KEY")
    private val sol = "gpt-6.2-sol"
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

    @Before
    fun requireKey() = assumeTrue("PA_LIVE_OPENAI_KEY not set", !key.isNullOrBlank())

    private fun adapter() = OpenAiResponsesAdapter(HttpClientFactory.create(debugLogging = false))

    private fun target() =
        LlmTestSupport.target(LlmTestSupport.provider(ApiFormat.OPENAI_RESPONSES), LlmTestSupport.model(sol, caps), key)

    private fun request(messages: List<LlmMessage>, effort: ReasoningEffort = ReasoningEffort.LOW) =
        ChatRequest(sol, "Be brief.", messages, 2_000, reasoningEffort = effort, tools = listOf(getTime))

    @Test
    fun `a tool round trip replays encrypted reasoning without an error`() = runBlocking {
        val question = LlmMessage.user("What time is it? Use the tool.")
        val first = adapter().stream(target(), request(listOf(question))).toList()
        val thinking = first.filterIsInstance<StreamEvent.ThinkingComplete>()
        assertThat(thinking.first().replay!!.json).contains("encrypted_content")
        val call = first.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        val assistant =
            LlmMessage(
                LlmRole.ASSISTANT,
                thinking.map { LlmPart.Thinking("", null, it.replay) } +
                    LlmPart.ToolCall(call.id, call.name, call.argumentsJson, call.replay)
            )
        val result = LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult(call.id, "2026-12-21 12:00", false)))
        val second = adapter().stream(target(), request(listOf(question, assistant, result))).toList()
        assertThat((second.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
    }

    @Test
    fun `a search gives sources and citations`() = runBlocking {
        val events =
            adapter().stream(
                target(),
                request(listOf(LlmMessage.user("Today's top headline? Cite it."))).copy(
                    tools = emptyList(),
                    webSearch = WebSearchSpec(3, "Europe/Berlin")
                )
            ).toList()
        assertThat(events.filterIsInstance<StreamEvent.ServerToolResult>()).isNotEmpty()
        assertThat(events.filterIsInstance<StreamEvent.TextBlockEnd>().flatMap { it.citations }).isNotEmpty()
        assertThat((events.last() as StreamEvent.Completed).usage!!.webSearchRequests).isAtLeast(1)
    }

    @Test
    fun `GPT-6_2 Sol takes max`() = runBlocking {
        val events =
            adapter().stream(target(), request(listOf(LlmMessage.user("Say OK.")), ReasoningEffort.MAX)).toList()
        assertThat(events.last()).isInstanceOf(StreamEvent.Completed::class.java)
    }
}
