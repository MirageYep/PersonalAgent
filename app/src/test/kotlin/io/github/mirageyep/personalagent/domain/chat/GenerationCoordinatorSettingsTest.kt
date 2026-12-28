package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.ALL_EFFORTS
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Test

/**
 * A new level or persona in the middle of a chat (PLAN §9.6.7). Each request either goes on where an earlier one ended,
 * byte for byte apart from the cache marks, or it is the one that was always sent, with everything at the top.
 */
class GenerationCoordinatorSettingsTest {
    private lateinit var w: ChatWorld
    private val caps =
        ModelCapabilities(tools = true, reasoning = true, reasoningEfforts = ALL_EFFORTS, canDisableReasoning = true)
    private val opus = testModel(modelId = "claude-opus-5-5", capabilities = caps)
    private val sol = testModel(id = "gpt", providerId = "openai", modelId = "gpt-6.2-sol", capabilities = caps)
    private val openAi = testProvider("openai", "OpenAI")
        .copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "https://api.openai.com/v1")
    private val cupcake = BuiltinPersonas.all(0).first { it.isDefault }
    private val ada = cupcake.copy(id = "ada", name = "Ada", systemPrompt = "Dry humour.", isDefault = false)

    private fun settingsTest(model: String = "m1", block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this, AppSettings(activeModelRef = model)) { currentTime }
        w.providers.rows.value = listOf(testProvider(), openAi)
        w.models.rows.value = listOf(opus, sol, opus.copy(id = "m2", modelId = "claude-opus-5-6"))
        w.personas.savePersona(ada)
        w.gateway.reply = answer
        w.conversations.saveConversation(testConversation("c1", 0))
        block()
    }

    private val answer: suspend FlowCollector<StreamEvent>.(ChatRequest) -> Unit = {
        emit(StreamEvent.Started("r", null))
        emit(StreamEvent.TextDelta("Answer ${w.gateway.streamed.size}"))
        emit(StreamEvent.Completed(StopReason.END_TURN, null))
    }

    private fun both(block: suspend TestScope.() -> Unit) {
        settingsTest("m1", block)
        settingsTest("gpt", block)
    }

    private suspend fun change(block: (Conversation) -> Conversation) = w.conversations.updateConversation("c1", block)

    private suspend fun level(value: ReasoningEffort?) = change { it.copy(effortOverride = value) }

    private suspend fun persona(id: String?) = change { it.copy(personaId = id) }

    private val last: ChatRequest get() = w.gateway.streamed.last().second

    private suspend fun TestScope.ask(text: String): ChatRequest {
        assertThat(w.coordinator.send("c1", text)).isTrue()
        advanceTimeBy(1_000)
        return last
    }

    private suspend fun leaf() = w.conversations.getConversation("c1")!!.activeLeafId!!

    private suspend fun TestScope.again(answer: String): ChatRequest {
        assertThat(w.coordinator.retry("c1", answer)).isTrue()
        advanceTimeBy(1_000)
        return last
    }

    // --- What the provider gets ---

    private fun body(request: ChatRequest): JsonObject = if (request.modelId == sol.modelId) {
        OpenAiResponsesAdapter.buildBody(sol, request)
    } else {
        AnthropicAdapter.buildBody(opus, testProvider().options, request)
    }

    private fun JsonElement.withoutMarks(): JsonElement = when (this) {
        is JsonObject -> JsonObject((this - "cache_control").mapValues { it.value.withoutMarks() })
        is JsonArray -> JsonArray(map { it.withoutMarks() })
        else -> this
    }

    private fun turns(request: ChatRequest): List<JsonElement> =
        body(request).withoutMarks().let { it as JsonObject }.let { (it["messages"] ?: it["input"]) as JsonArray }

    private fun top(request: ChatRequest) = (body(request).withoutMarks() as JsonObject) - "messages" - "input"

    /** [earlier] is the beginning of [later]; the last [open] turns may differ, such as the question asked again. */
    private fun assertGoesOn(earlier: ChatRequest, later: ChatRequest, open: Int = 0) {
        assertThat(top(later)).isEqualTo(top(earlier))
        val before = turns(earlier).dropLast(open)
        assertThat(turns(later).take(before.size)).isEqualTo(before)
    }

    /** What was always sent: everything at the top, nothing further down. */
    private fun assertAnew(request: ChatRequest, level: ReasoningEffort?, name: String = "Companion") {
        assertThat(request.start).isNull()
        assertThat(request.messages.mapNotNull { it.settings }).isEmpty()
        assertThat(request.reasoningEffort).isEqualTo(level)
        assertThat(request.system).startsWith("You are $name,")
        assertThat(
            turns(request).map {
                it.toString()
            }.filter { "configuration_update" in it || "another persona" in it }
        )
            .isEmpty()
    }

    private fun said(request: ChatRequest): List<String> = turns(request).map { it.toString() }.mapNotNull { turn ->
        val level = Regex(""""effort":"(\w+)"""").find(turn)?.groupValues?.get(1)
        val name = Regex("""From now on you are (\w+)""").find(turn)?.groupValues?.get(1)
        listOfNotNull(name, level).joinToString(" ").ifEmpty { null }
    }

    // --- Levels ---

    @Test
    fun `a new level, and back to Default, go on where the chat was`() = both {
        val one = ask("One")
        assertAnew(one, null)
        val two = ask("Two")
        assertAnew(two, null)
        assertGoesOn(one, two)
        level(ReasoningEffort.MAX)
        val three = ask("Three")
        assertGoesOn(two, three)
        assertThat(said(three)).containsExactly("max")
        val four = ask("Four")
        assertGoesOn(three, four)
        assertThat(said(four)).containsExactly("max")
        level(null)
        val five = ask("Five")
        assertGoesOn(four, five)
        assertThat(said(five)).containsExactly("max", "medium").inOrder()
        assertThat(five.reasoningEffort).isNull()
    }

    @Test
    fun `the level that Default stands for is no change`() = both {
        val one = ask("One")
        level(ReasoningEffort.MEDIUM)
        val two = ask("Two")
        assertThat(two.start).isNull()
        assertGoesOn(one, two)
        assertThat(said(two)).isEmpty()
    }

    @Test
    fun `off begins anew, in both directions`() = both {
        ask("One")
        level(ReasoningEffort.NONE)
        assertAnew(ask("Two"), ReasoningEffort.NONE)
        level(ReasoningEffort.HIGH)
        assertAnew(ask("Three"), ReasoningEffort.HIGH)
        level(ReasoningEffort.LOW)
        assertThat(said(ask("Four"))).containsExactly("low")
    }

    @Test
    fun `an answer written again keeps the chat before it, with Claude the question too`() = both {
        ask("One")
        val two = ask("Two")
        level(ReasoningEffort.HIGH)
        val again = again(leaf())
        assertGoesOn(two, again, open = if (again.modelId == sol.modelId) 1 else 0)
        assertThat(said(again)).containsExactly("high")
    }

    @Test
    fun `each version of an answer keeps the settings it was written with`() = both {
        ask("One")
        ask("Two")
        val old = leaf()
        level(ReasoningEffort.HIGH)
        val again = again(old)
        val new = leaf()
        val afterNew = ask("After the new one")
        assertGoesOn(again, afterNew)
        assertThat(said(afterNew)).containsExactly("high")

        assertThat(w.coordinator.showVariant("c1", old)).isTrue()
        assertThat(said(ask("After the old one"))).containsExactly("high")
        assertThat(w.coordinator.showVariant("c1", new)).isTrue()
        level(null)
        val back = ask("Default after the new one")
        assertThat(said(back)).containsExactly("high", "medium").inOrder()
    }

    @Test
    fun `the first answer written again`() = both {
        val one = ask("One")
        level(ReasoningEffort.HIGH)
        val again = again(leaf())
        if (again.modelId == sol.modelId) {
            // Nothing is documented about an update there, so the level stands at the top of the body.
            assertThat(turns(again)).isEqualTo(turns(one))
            assertThat(top(again).toString()).contains(""""effort":"high"""")
        } else {
            assertGoesOn(one, again)
        }
        assertGoesOn(again, ask("Two"))
    }

    // --- Personas ---

    @Test
    fun `another persona, and back, with its text at the question`() = both {
        val one = ask("One")
        persona("ada")
        val two = ask("Two")
        assertGoesOn(one, two)
        assertThat(said(two)).containsExactly("Ada")
        assertThat(turns(two).toString()).contains("Dry humour.")
        assertThat(two.start?.anewSystem).startsWith("You are Ada,")
        persona(null)
        val three = ask("Three")
        assertGoesOn(two, three)
        assertThat(said(three)).containsExactly("Ada", "Companion").inOrder()
    }

    @Test
    fun `a persona and a level together, as a mode sets them`() = both {
        val one = ask("One")
        change { it.copy(personaId = "ada", effortOverride = ReasoningEffort.LOW) }
        val two = ask("Two")
        assertGoesOn(one, two)
        assertThat(said(two).joinToString(" ")).isEqualTo("Ada low")
    }

    @Test
    fun `an edited or deleted persona is not sent again with its old text`() = both {
        ask("One")
        persona("ada")
        ask("Two")
        w.personas.savePersona(ada.copy(systemPrompt = "Kind words."))
        val edited = ask("Three")
        assertAnew(edited, null, "Ada")
        assertThat(edited.toString()).doesNotContain("Dry humour")

        persona(null)
        assertThat(said(ask("Four"))).containsExactly("Companion")
        w.personas.deletePersona("ada")
        val deleted = ask("Five")
        assertAnew(deleted, null)
        assertThat(deleted.toString()).doesNotContain("Kind words")
    }

    @Test
    fun `a persona without memory begins anew, in both directions`() = both {
        w.personas.savePersona(ada.copy(usesMemory = !cupcake.usesMemory))
        ask("One")
        persona("ada")
        assertAnew(ask("Two"), null, "Ada")
        persona(null)
        assertAnew(ask("Three"), null)
    }

    // --- Models, time and everything else ---

    @Test
    fun `each model has a beginning of its own and finds it again`() = settingsTest {
        ask("One")
        level(ReasoningEffort.HIGH)
        val two = ask("Two")
        change { it.copy(modelOverrideRef = "m2") }
        assertAnew(ask("With the other"), ReasoningEffort.HIGH)
        change { it.copy(modelOverrideRef = null) }
        val back = ask("Back")
        assertGoesOn(two, back)
        assertThat(said(back)).containsExactly("high")
    }

    @Test
    fun `after the cache has ended, the chat begins with the settings of now`() = both {
        ask("One")
        persona("ada")
        level(ReasoningEffort.LOW)
        advanceTimeBy(3_600_001)
        assertAnew(ask("Two"), ReasoningEffort.LOW, "Ada")
    }

    @Test
    fun `about you, the cache setting and extra fields begin anew`() = settingsTest {
        ask("One")
        level(ReasoningEffort.HIGH)
        assertThat(ask("Two").start).isNotNull()
        w.profile.update { it.copy(preferredName = "Alex") }
        assertAnew(ask("Three"), ReasoningEffort.HIGH)
        level(ReasoningEffort.LOW)
        w.settings.update { it.copy(promptCache = PromptCacheMode.OFF) }
        assertAnew(ask("Four"), ReasoningEffort.LOW)
        w.settings.update { it.copy(promptCache = PromptCacheMode.ONE_HOUR) }
        w.providers.rows.value = listOf(testProvider().copy(baseUrl = "http://10.0.2.2:8787"))
        assertAnew(ask("Five"), ReasoningEffort.LOW)
    }

    @Test
    fun `a question with a picture keeps its settings`() = settingsTest {
        w.models.rows.value = listOf(opus.copy(capabilities = caps.copy(vision = true)))
        ask("One")
        level(ReasoningEffort.HIGH)
        w.coordinator.send("c1", "What is this?", listOf(Attachment("a.jpg", "image/jpeg", 4, 3)))
        advanceTimeBy(1_000)
        assertThat(turns(last).toString()).contains("b64:a.jpg")
        assertThat(said(last)).containsExactly("high")
        assertGoesOn(last, ask("And now?"))
    }

    @Test
    fun `an edited question keeps what stands before it`() = both {
        ask("One")
        level(ReasoningEffort.MAX)
        val two = ask("Two")
        val question = w.conversations.observeMessages("c1").first().first { it.text() == "Two" }
        level(ReasoningEffort.LOW)
        w.coordinator.edit("c1", question.id, "Two, please")
        advanceTimeBy(1_000)
        assertGoesOn(two, last, open = 2)
        assertThat(said(last)).containsExactly("low")
    }

    @Test
    fun `a request that never arrived changes nothing`() = both {
        val one = ask("One")
        w.gateway.reply = { throw LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "no")) }
        level(ReasoningEffort.MAX)
        ask("Two")
        w.gateway.reply = answer
        level(ReasoningEffort.LOW)
        val three = ask("Three")
        assertGoesOn(one, three, open = 0)
        assertThat(said(three)).containsExactly("low")
    }

    @Test
    fun `tool steps keep the change where it is, and Continue needs the same settings`() = settingsTest {
        w.settings.update { it.copy(toolMaxSteps = 2) }
        ask("One")
        level(ReasoningEffort.HIGH)
        var n = 0
        w.gateway.reply = {
            val id = "t${n++}"
            emit(StreamEvent.Started("r", null))
            emit(StreamEvent.ToolCallStart(0, id, "get_time"))
            emit(StreamEvent.ToolCallComplete(0, id, "get_time", "{}", null))
            emit(StreamEvent.Completed(StopReason.TOOL_USE, null))
        }
        ask("Loop")
        val (first, second) = w.gateway.streamed.takeLast(2).map { it.second }
        assertGoesOn(first, second)
        assertThat(said(second)).containsExactly("high")

        advanceTimeBy(7_200_000)
        assertThat(w.coordinator.continueReply("c1", leaf())).isTrue()
        advanceTimeBy(1_000)
        assertGoesOn(second, w.gateway.streamed[3].second)

        level(ReasoningEffort.LOW)
        assertThat(w.coordinator.continueReply("c1", leaf())).isTrue()
        advanceTimeBy(1_000)
        assertAnew(last, ReasoningEffort.LOW)
    }

    @Test
    fun `a scheduled task in the chat neither uses nor changes the record`() = both {
        val one = ask("One")
        level(ReasoningEffort.HIGH)
        w.coordinator.sendTask("c1", "The news", emptyList(), "task", RunLimits(web = false))
        advanceTimeBy(1_000)
        assertAnew(last, ReasoningEffort.HIGH)
        val two = ask("Two")
        assertGoesOn(one, two)
        assertThat(said(two)).containsExactly("high")
    }

    @Test
    fun `stopping everything forgets how the chats began`() = both {
        ask("One")
        level(ReasoningEffort.HIGH)
        w.coordinator.stopAll()
        assertAnew(ask("Two"), ReasoningEffort.HIGH)
        advanceUntilIdle()
    }
}
