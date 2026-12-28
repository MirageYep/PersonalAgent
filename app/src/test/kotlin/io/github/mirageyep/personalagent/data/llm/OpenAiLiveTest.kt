package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.catalog.CatalogParser
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ChatStart
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.ToolSupport
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import java.io.File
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

    /**
     * Settles the VERIFY items of PLAN §9.6.7 for every GPT-6 model of the catalog. The API gives the cache time to
     * settle no promise, so a miss is reported by model; one that never hits leaves `MidChat`.
     */
    @Test
    fun `a new level and persona read the chat so far from the cache`() = runBlocking {
        val models =
            CatalogParser.models(File("src/main/assets/catalog/models.json").readText()).models.map { it.modelId }
                .filter(ToolSupport::isGpt6).distinct()
        val first = TurnSettings(ReasoningEffort.MEDIUM, "From now on you are Cupcake.")
        val ada = TurnSettings(ReasoningEffort.HIGH, "From now on you are Ada, no longer Cupcake.")
        val problems =
            models.mapNotNull { id ->
                val system = "You are Cupcake. Answer in one word. Chat ${System.nanoTime()}."
                val question = "Keep this text: " + "lorem ipsum dolor sit amet ".repeat(400)
                val chat =
                    listOf(
                        LlmMessage.user(question).copy(settings = first),
                        LlmMessage.assistant("Done."),
                        LlmMessage.user("What is your name?").copy(settings = ada)
                    )
                val start = ChatStart(first, system, null)
                val to =
                    LlmTestSupport.target(
                        LlmTestSupport.provider(ApiFormat.OPENAI_RESPONSES),
                        LlmTestSupport.model(id, caps),
                        key
                    )
                try {
                    adapter().stream(to, ChatRequest(id, system, chat.take(1), 2_000, start = start)).toList()
                    val events = adapter().stream(to, ChatRequest(id, system, chat, 2_000, start = start)).toList()
                    val read = events.filterIsInstance<StreamEvent.Completed>().single().usage?.cacheReadTokens ?: 0
                    val text = events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text }
                    "$id: read $read, said $text".takeIf { read < 1_500 || "Ada" !in text }
                } catch (e: LlmError) {
                    "$id: ${e.details?.providerMessage ?: e}"
                }
            }
        assertThat(problems).isEmpty()
    }

    @Test
    fun `GPT-6_2 Sol takes max`() = runBlocking {
        val events =
            adapter().stream(target(), request(listOf(LlmMessage.user("Say OK.")), ReasoningEffort.MAX)).toList()
        assertThat(events.last()).isInstanceOf(StreamEvent.Completed::class.java)
    }
}
