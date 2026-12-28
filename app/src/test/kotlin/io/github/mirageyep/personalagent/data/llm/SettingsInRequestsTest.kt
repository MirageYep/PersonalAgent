package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ChatStart
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import io.github.mirageyep.personalagent.domain.llm.begunAnew
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import kotlinx.serialization.json.JsonArray
import org.junit.Test

/** A new level or persona in the middle of a chat, as Claude and GPT-6 are told (PLAN §9.6.7). */
class SettingsInRequestsTest {
    private val opus = "claude-opus-5-5"
    private val sol = "gpt-6.2-sol"
    private val first = TurnSettings(ReasoningEffort.MEDIUM, "From now on you are Cupcake.")
    private val hard = first.copy(level = ReasoningEffort.MAX)
    private val ada = first.copy(persona = "From now on you are Ada.\nDry humour.")
    private val getTime = ToolSpec("get_time", "Current date and time.", """{"type":"object","properties":{}}""")

    /** Questions with these settings, and an answer to each but the last. */
    private fun chat(vararg settings: TurnSettings?) = settings.flatMapIndexed { i, it ->
        listOf(LlmMessage.user("Question ${i + 1}").copy(settings = it), LlmMessage.assistant("Answer ${i + 1}"))
    }.dropLast(1)

    private fun request(model: String, messages: List<LlmMessage>) = ChatRequest(
        model,
        "You are Cupcake.",
        messages,
        16_000,
        cache = PromptCacheSpec(CacheLifetime.ONE_HOUR).takeIf { model == opus },
        start = ChatStart(first, "You are Ada.", ReasoningEffort.MAX)
    )

    private fun claude(vararg settings: TurnSettings?) = claude(chat(*settings))

    private fun claude(messages: List<LlmMessage>) = claude(request(opus, messages))

    private fun claude(request: ChatRequest) = AnthropicAdapter.buildBody(model(opus), ProviderOptions(), request)

    private fun gpt(vararg settings: TurnSettings?) =
        OpenAiResponsesAdapter.buildBody(model(sol), request(sol, chat(*settings)))

    @Test
    fun `Claude hears of a level right after the question`() =
        assertGolden("anthropic_settings_level", claude(first, hard, first))

    @Test
    fun `Claude hears of a persona right after the question`() =
        assertGolden("anthropic_settings_persona", claude(first, ada))

    @Test
    fun `Claude hears of both in one message`() = assertGolden("anthropic_settings_both", claude(first, hard, ada))

    @Test
    fun `in a tool loop the change keeps its place between the question and the first call`() {
        val call = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, opus, "{}")
        val messages =
            chat(first, hard) +
                LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.ToolCall("toolu_1", "get_time", "{}", call))) +
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("toolu_1", "Sunday", isError = false)))
        assertGolden("anthropic_settings_tool_step", claude(request(opus, messages).copy(tools = listOf(getTime))))
    }

    @Test
    fun `questions without an answer between them are one turn with the later settings`() {
        val messages = chat(first) + LlmMessage.user("Again").copy(settings = hard)
        val roles = (claude(messages)["messages"] as JsonArray).map { it.obj()?.str("role") }
        assertThat(roles).containsExactly("user", "system").inOrder()
    }

    @Test
    fun `GPT hears of a level right before the question`() =
        assertGolden("openai_responses_settings_level", gpt(first, hard, first))

    @Test
    fun `GPT hears of a persona right before the question`() =
        assertGolden("openai_responses_settings_persona", gpt(first, ada))

    @Test
    fun `GPT hears of the persona, then of the level`() =
        assertGolden("openai_responses_settings_both", gpt(first, hard, ada))

    @Test
    fun `at GPT's first question the level goes to the top`() =
        assertGolden("openai_responses_settings_first_question", gpt(ada.copy(level = ReasoningEffort.HIGH), first))

    @Test
    fun `without a change, and begun anew, the body is that of a plain request`() {
        val plain = request(opus, chat(null, null)).copy(start = null)
        assertThat(claude(first, first)).isEqualTo(claude(plain))
        assertThat(claude(request(opus, chat(first, hard)).begunAnew()))
            .isEqualTo(claude(plain.copy(system = "You are Ada.", reasoningEffort = ReasoningEffort.MAX)))
        val plainGpt = request(sol, chat(null, null)).copy(start = null)
        assertThat(gpt(first, first)).isEqualTo(OpenAiResponsesAdapter.buildBody(model(sol), plainGpt))
    }
}
