package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** OpenAI Responses (PLAN §9.4.20): request bodies, the replay rule and stream events. */
class OpenAiResponsesAdapterTest {
    private val sol = "gpt-6.2-sol"
    private val solCaps =
        ModelCapabilities(
            vision = true,
            tools = true,
            reasoning = true,
            reasoningEfforts = LlmTestSupport.ALL_EFFORTS,
            canDisableReasoning = false,
            temperature = false
        )
    private val listDir = ToolSpec("list_dir", "List a folder.", """{"type":"object","properties":{}}""")
    private val getTime =
        ToolSpec(
            "get_time",
            "Current date and time.",
            """{"type":"object","properties":{"timezone":{"type":"string"}}}"""
        )

    private fun replay(json: String, modelId: String = sol, format: ApiFormat = ApiFormat.OPENAI_RESPONSES) =
        ProviderReplay(format, modelId, json)

    private val reasoningA =
        """{"id":"rs_A","type":"reasoning","summary":[{"type":"summary_text","text":"List the folder first."}],""" +
            """"encrypted_content":"ZW5jLUE="}"""
    private val callA =
        """{"id":"fc_A","type":"function_call","status":"completed","arguments":"{}","call_id":"call_A",""" +
            """"name":"list_dir"}"""
    private val messageB =
        """{"id":"msg_B","type":"message","status":"completed","role":"assistant",""" +
            """"content":[{"type":"output_text","text":"Nothing to tidy.","annotations":[]}]}"""

    /** One tool round of [modelId] stored under [format]: thinking, a call, its result, then the answer. */
    private fun toolTurn(modelId: String = sol, format: ApiFormat = ApiFormat.OPENAI_RESPONSES) = listOf(
        LlmMessage.user("Tidy my project"),
        LlmMessage(
            LlmRole.ASSISTANT,
            listOf(
                LlmPart.Thinking("List the folder first.", null, replay(reasoningA, modelId, format)),
                LlmPart.ToolCall("call_A", "list_dir", "{}", replay(callA, modelId, format))
            )
        ),
        LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("call_A", "./ (0 entries)", false)))
    )

    private fun request(
        messages: List<LlmMessage> = listOf(LlmMessage.user("Hi")),
        effort: ReasoningEffort? = null,
        tools: List<ToolSpec> = emptyList(),
        includeThinking: Boolean = true,
        replayThinking: Boolean = true,
        temperature: Double? = null,
        modelId: String = sol,
        maxOutput: Int = 16_000
    ) = ChatRequest(
        modelId = modelId,
        system = "You are Cupcake.",
        messages = messages,
        maxOutputTokens = maxOutput,
        temperature = temperature,
        reasoningEffort = effort,
        includeThinking = includeThinking,
        tools = tools,
        replayThinking = replayThinking
    )

    private fun body(req: ChatRequest, caps: ModelCapabilities = solCaps) =
        OpenAiResponsesAdapter.buildBody(model(req.modelId, caps), req)

    private fun JsonObject.input() = this["input"]!!.jsonArray

    @Test
    fun `basic request puts the system prompt first as a developer message`() {
        val b = body(request(effort = ReasoningEffort.HIGH, temperature = 0.5))
        assertGolden("openai_responses_basic", b)
        assertThat(b["instructions"]).isNull()
        assertThat(b["store"]).isEqualTo(JsonPrimitive(false))
        assertThat(b["temperature"]).isNull()
    }

    @Test
    fun `effort none only where the model allows it, and then temperature and no summary`() {
        val strict = body(request(effort = ReasoningEffort.NONE, temperature = 0.5))
        assertThat(strict["reasoning"]!!.jsonObject.keys).containsExactly("summary")
        assertThat(strict["temperature"]).isNull()
        val luna = solCaps.copy(canDisableReasoning = true, temperature = true)
        val off = body(request(effort = ReasoningEffort.NONE, temperature = 0.5, modelId = "gpt-6-luna"), luna)
        assertThat(off["reasoning"]).isEqualTo(JsonObject(mapOf("effort" to JsonPrimitive("none"))))
        assertThat(off["temperature"]).isEqualTo(JsonPrimitive(0.5))
        assertThat(off["include"]).isNull()
        val hidden = body(request(includeThinking = false, replayThinking = false))
        assertThat(hidden["reasoning"]).isNull()
        assertThat(hidden["include"]).isNull()
        val plain = body(request(temperature = 0.2, modelId = "gpt-4o"), ModelCapabilities(temperature = true))
        assertThat(plain["temperature"]).isEqualTo(JsonPrimitive(0.2))
        assertThat(plain["reasoning"]).isNull()
    }

    @Test
    fun `max_output_tokens is at least 16 and the extra body wins`() = runTest {
        assertThat(body(request(maxOutput = 4))["max_output_tokens"]).isEqualTo(JsonPrimitive(16))
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("openai_responses_text.sse")))
        val p =
            provider(ApiFormat.OPENAI_RESPONSES)
                .copy(extraBody = JsonObject(mapOf("store" to JsonPrimitive(true))))
        OpenAiResponsesAdapter(rec.client).stream(target(p, model(sol, solCaps)), request()).toList()
        assertThat(rec.requests.single().url.toString()).isEqualTo("https://api.openai.com/v1/responses")
        assertThat(rec.lastBody["store"]).isEqualTo(JsonPrimitive(true))
    }

    @Test
    fun `tool loop replays reasoning and calls as received to the same model`() {
        val b = body(request(toolTurn(), tools = listOf(listDir)))
        assertGolden("openai_responses_tools_loop", b)
        val tools = b["tools"]!!.jsonArray
        assertThat(tools.map { it.jsonObject["strict"] }).containsExactly(JsonPrimitive(false))
    }

    @Test
    fun `parallel calls follow one reasoning item, with outputs in call order`() {
        val reasoning =
            """{"id":"rs_P","type":"reasoning","summary":[],"encrypted_content":"ZW5jLVA="}"""
        val c1 = """{"id":"fc_1","type":"function_call","arguments":"{}","call_id":"call_1","name":"get_time"}"""
        val c2 = """{"id":"fc_2","type":"function_call","arguments":"{}","call_id":"call_2","name":"list_dir"}"""
        val messages =
            listOf(
                LlmMessage.user("Both"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("", null, replay(reasoning)),
                        LlmPart.ToolCall("call_1", "get_time", "{}", replay(c1)),
                        LlmPart.ToolCall("call_2", "list_dir", "{}", replay(c2))
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(LlmPart.ToolResult("call_1", "12:00", false), LlmPart.ToolResult("call_2", "empty", false))
                )
            )
        assertGolden("openai_responses_parallel_calls", body(request(messages, tools = listOf(getTime, listDir))))
    }

    @Test
    fun `another model's or format's history goes flat, without thinking`() {
        val claude = toolTurn("claude-sonnet-5-5", ApiFormat.ANTHROPIC_MESSAGES)
        val chat = toolTurn(sol, ApiFormat.OPENAI_CHAT)
        val tail = listOf(LlmMessage.assistant("Nothing to tidy."), LlmMessage.user("Thanks"))
        val b = body(request(claude + tail, tools = listOf(listDir)))
        assertGolden("openai_responses_replay_other_model", b)
        assertThat(body(request(chat + tail, tools = listOf(listDir))).input()).isEqualTo(b.input())
    }

    @Test
    fun `without replayed thinking the same model gets no reasoning, no ids and id-less calls`() {
        val answer =
            LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text("Nothing to tidy.", replay(messageB))))
        val b = body(request(toolTurn() + answer + LlmMessage.user("Thanks"), replayThinking = false))
        assertGolden("openai_responses_flat_same_model", b)
        assertThat(b.toString()).doesNotContain("rs_A")
        assertThat(b.toString()).doesNotContain("fc_A")
        assertThat(b.toString()).doesNotContain("msg_B")
    }

    @Test
    fun `reasoning never goes without its raw follower or its encrypted content`() {
        val noEncrypted = """{"id":"rs_N","type":"reasoning","summary":[]}"""
        val msgN =
            """{"id":"msg_N","type":"message","role":"assistant","content":[{"type":"output_text","text":"Hi."}]}"""
        val messages =
            listOf(
                LlmMessage.user("One"),
                // Followed by a call stored for another model: the reasoning is left out, the call flattened.
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("x", null, replay(reasoningA)),
                        LlmPart.ToolCall("call_X", "list_dir", "{}", replay(callA, "gpt-6-luna"))
                    )
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("call_X", "empty", false))),
                // Without encrypted content: the reasoning is left out, and its message goes as text (no id).
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(LlmPart.Thinking("", null, replay(noEncrypted)), LlmPart.Text("Hi.", replay(msgN)))
                ),
                LlmMessage.user("Two")
            )
        val b = body(request(messages, tools = listOf(listDir)))
        assertGolden("openai_responses_dangling_reasoning", b)
        assertThat(b.toString()).doesNotContain("rs_")
        assertThat(b.toString()).doesNotContain("msg_N")
    }

    @Test
    fun `a call after left-out reasoning loses its id`() {
        val noEncrypted = """{"id":"rs_N","type":"reasoning","summary":[]}"""
        val messages =
            listOf(
                LlmMessage.user("Tidy"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("", null, replay(noEncrypted)),
                        LlmPart.ToolCall("call_A", "list_dir", "{}", replay(callA))
                    )
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("call_A", "empty", false)))
            )
        val items = body(request(messages, tools = listOf(listDir))).input()
        val call = items.single { it.jsonObject["type"]?.jsonPrimitive?.content == "function_call" }.jsonObject
        assertThat(call["id"]).isNull()
        assertThat(call["call_id"]).isEqualTo(JsonPrimitive("call_A"))
    }

    @Test
    fun `images go as input_image data URLs in their place`() {
        val messages =
            listOf(
                LlmMessage(
                    LlmRole.USER,
                    listOf(LlmPart.Image("image/png", "iVBORw0KGgo="), LlmPart.Text("What is this?"))
                )
            )
        assertGolden("openai_responses_image", body(request(messages)))
    }

    @Test
    fun `a text stream gives thinking, text, usage with cache counts and end turn`() = runTest {
        val events = stream("openai_responses_text.sse")
        assertThat(events.first()).isEqualTo(StreamEvent.Started("resp_1", sol))
        assertThat(events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text })
            .isEqualTo("Hello there!")
        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text })
            .isEqualTo("Greet back.")
        val thinking = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        assertThat(thinking.replay!!.json).contains("\"encrypted_content\":\"ZW5jLTE=\"")
        assertThat(thinking.replay!!.apiFormat).isEqualTo(ApiFormat.OPENAI_RESPONSES)
        val end = events.filterIsInstance<StreamEvent.TextBlockEnd>().single()
        assertThat(end.citations).isEmpty()
        assertThat(end.replay!!.json).contains("\"id\":\"msg_1\"")
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(done.usage)
            .isEqualTo(TokenUsage(6_000, 400, 5_200, 800, 150, cacheWrite1hTokens = 0))
    }

    @Test
    fun `a tool stream gives two summary parts and a call whose replay is the done item`() = runTest {
        val events = stream("openai_responses_reasoning_tool.sse")
        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text })
            .isEqualTo("List the folder first.\n\nThen tidy.")
        assertThat(events.filterIsInstance<StreamEvent.ToolCallStart>().single())
            .isEqualTo(StreamEvent.ToolCallStart(1, "call_A", "list_dir"))
        assertThat(events.filterIsInstance<StreamEvent.ToolCallDelta>().joinToString("") { it.argumentsDelta })
            .isEqualTo("""{"path":"."}""")
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(call.argumentsJson).isEqualTo("""{"path":"."}""")
        assertThat(call.replay!!.json).contains("\"id\":\"fc_A\"")
        assertThat(call.replay!!.json).contains("\"status\":\"completed\"")
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.TOOL_USE)
        val parallel = stream("openai_responses_parallel_tools.sse")
        assertThat(parallel.filterIsInstance<StreamEvent.ToolCallComplete>().map { it.id })
            .containsExactly("call_1", "call_2").inOrder()
    }

    @Test
    fun `incomplete, refusal, failed, error events and truncation`() = runTest {
        val incomplete = stream("openai_responses_incomplete.sse").last() as StreamEvent.Completed
        assertThat(incomplete.stopReason).isEqualTo(StopReason.MAX_TOKENS)
        assertThat(incomplete.usage!!.inputTokens).isEqualTo(120)
        val refusal = stream("openai_responses_refusal.sse")
        assertThat(refusal.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text })
            .isEqualTo("I can't help with that.")
        assertThat((refusal.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.REFUSAL)
        assertThat(failure("openai_responses_failed.sse")).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(failure("openai_responses_error_event.sse")).isInstanceOf(LlmError.RateLimited::class.java)
        val truncated = failure("openai_responses_truncated.sse")
        assertThat((truncated as LlmError.Network).kind).isEqualTo(NetKind.INTERRUPTED)
    }

    @Test
    fun `items without deltas give their text and summary when done`() = runTest {
        val events = stream("openai_responses_done_only.sse")
        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>().single().text)
            .isEqualTo("First idea.\n\nSecond idea.")
        assertThat(events.filterIsInstance<StreamEvent.TextDelta>().single().text).isEqualTo("Whole answer.")
    }

    @Test
    fun `models come from the shared OpenAI list`() = runTest {
        val rec =
            LlmTestSupport.Recorder {
                respond(fixture("openai_models.json"), HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
            }
        val models =
            OpenAiResponsesAdapter(rec.client).listModels(
                ResolvedProvider(
                    provider(ApiFormat.OPENAI_RESPONSES),
                    LlmTestSupport.FAKE_KEY
                )
            )
        assertThat(models).isNotEmpty()
        assertThat(rec.requests.single().url.toString()).isEqualTo("https://api.openai.com/v1/models")
    }

    private suspend fun stream(name: String): List<StreamEvent> {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture(name)))
        return OpenAiResponsesAdapter(rec.client)
            .stream(target(provider(ApiFormat.OPENAI_RESPONSES), model(sol, solCaps)), request())
            .toList()
    }

    private suspend fun failure(name: String): Throwable? = runCatching { stream(name) }.exceptionOrNull()
}
