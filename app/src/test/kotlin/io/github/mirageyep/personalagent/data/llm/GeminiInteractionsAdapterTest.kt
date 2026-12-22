package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.gemini.GeminiInteractionsAdapter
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
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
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
import org.junit.Test

/** Gemini Interactions (PLAN §9.4.21): request bodies, the replay rule, stream events and the model list. */
class GeminiInteractionsAdapterTest {
    private val helium = "gemini-helium"
    private val caps =
        ModelCapabilities(
            vision = true,
            tools = true,
            reasoning = true,
            reasoningEfforts =
                listOf(
                    ReasoningEffort.MINIMAL,
                    ReasoningEffort.LOW,
                    ReasoningEffort.MEDIUM,
                    ReasoningEffort.HIGH,
                    ReasoningEffort.XHIGH
                ),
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

    private fun replay(json: String, modelId: String = helium, format: ApiFormat = ApiFormat.GEMINI_INTERACTIONS) =
        ProviderReplay(format, modelId, json)

    private val thoughtA =
        """{"type":"thought","signature":"c2lnLUE=","summary":[{"type":"text","text":"List the folder first."}]}"""
    private val callA = """{"type":"function_call","id":"fc_A","name":"list_dir","arguments":{}}"""
    private val thoughtB = """{"type":"thought","signature":"c2lnLUI="}"""
    private val answerB = """{"type":"model_output","content":[{"type":"text","text":"Nothing to tidy."}]}"""

    /** One tool round of [modelId] stored under [format]: a thought, a call and its result. */
    private fun toolTurn(modelId: String = helium, format: ApiFormat = ApiFormat.GEMINI_INTERACTIONS) = listOf(
        LlmMessage.user("Tidy my project"),
        LlmMessage(
            LlmRole.ASSISTANT,
            listOf(
                LlmPart.Thinking("List the folder first.", "c2lnLUE=", replay(thoughtA, modelId, format)),
                LlmPart.ToolCall("fc_A", "list_dir", "{}", replay(callA, modelId, format))
            )
        ),
        LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("fc_A", "./ (0 entries)", false)))
    )

    /** The answer that ends [toolTurn], thought included. */
    private fun answer(modelId: String = helium, format: ApiFormat = ApiFormat.GEMINI_INTERACTIONS) = LlmMessage(
        LlmRole.ASSISTANT,
        listOf(
            LlmPart.Thinking("", "c2lnLUI=", replay(thoughtB, modelId, format)),
            LlmPart.Text("Nothing to tidy.", replay(answerB, modelId, format))
        )
    )

    private fun request(
        messages: List<LlmMessage> = listOf(LlmMessage.user("Hi")),
        effort: ReasoningEffort? = null,
        tools: List<ToolSpec> = emptyList(),
        includeThinking: Boolean = true,
        replayThinking: Boolean = true,
        maxOutput: Int = 16_000
    ) = ChatRequest(
        modelId = helium,
        system = "You are Cupcake.",
        messages = messages,
        maxOutputTokens = maxOutput,
        temperature = 0.5,
        reasoningEffort = effort,
        includeThinking = includeThinking,
        tools = tools,
        stop = listOf("END"),
        replayThinking = replayThinking
    )

    private fun body(req: ChatRequest, capabilities: ModelCapabilities = caps) =
        GeminiInteractionsAdapter.buildBody(model(req.modelId, capabilities), req)

    private fun JsonObject.input() = this["input"]!!.jsonArray

    private fun JsonObject.config() = this["generation_config"]!!.jsonObject

    @Test
    fun `basic request is stateless and never sends sampling fields`() {
        val b = body(request(effort = ReasoningEffort.HIGH))
        assertGolden("gemini_basic", b)
        assertThat(b["store"]).isEqualTo(JsonPrimitive(false))
        for (field in listOf("temperature", "top_p", "top_k", "stop_sequences")) {
            assertThat(b.toString()).doesNotContain(field)
        }
        assertThat(body(request().copy(system = " "))["system_instruction"]).isNull()
    }

    @Test
    fun `only levels the model lists are sent, and summaries only when thinking is shown`() {
        val lite = caps.copy(reasoningEfforts = listOf(ReasoningEffort.MINIMAL, ReasoningEffort.HIGH))
        assertThat(body(request(effort = ReasoningEffort.XHIGH), lite).config()["thinking_level"]).isNull()
        assertThat(body(request(effort = ReasoningEffort.MINIMAL), lite).config()["thinking_level"])
            .isEqualTo(JsonPrimitive("minimal"))
        // Gemini 3 and 4 cannot stop thinking, whatever a model's settings say.
        val off = caps.copy(reasoningEfforts = caps.reasoningEfforts + ReasoningEffort.NONE, canDisableReasoning = true)
        assertThat(body(request(effort = ReasoningEffort.NONE), off).config()["thinking_level"]).isNull()
        assertThat(body(request(includeThinking = false)).config()["thinking_summaries"]).isNull()
        val plain = body(request(effort = ReasoningEffort.HIGH), ModelCapabilities(temperature = true)).config()
        assertThat(plain.keys).containsExactly("max_output_tokens")
    }

    @Test
    fun `replies are capped at what a stream can hold and the extra body wins`() = runTest {
        assertThat(body(request(maxOutput = 4_000)).config()["max_output_tokens"]).isEqualTo(JsonPrimitive(4_000))
        assertThat(body(request(maxOutput = 128_000)).config()["max_output_tokens"]).isEqualTo(JsonPrimitive(65_536))
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("gemini_text.sse")))
        val p = gemini().copy(extraBody = JsonObject(mapOf("store" to JsonPrimitive(true))))
        GeminiInteractionsAdapter(rec.client).stream(target(p, model(helium, caps)), request()).toList()
        val sent = rec.requests.single()
        assertThat(sent.url.toString()).isEqualTo("https://generativelanguage.googleapis.com/v1beta/interactions")
        assertThat(sent.headers["x-goog-api-key"]).isEqualTo(LlmTestSupport.FAKE_KEY)
        assertThat(sent.headers["Authorization"]).isNull()
        assertThat(sent.headers["Api-Revision"]).isNull()
        assertThat(rec.lastBody["store"]).isEqualTo(JsonPrimitive(true))
    }

    @Test
    fun `a tool loop sends thoughts and calls back as received`() {
        val b = body(request(toolTurn(), effort = ReasoningEffort.HIGH, tools = listOf(listDir), maxOutput = 65_536))
        assertGolden("gemini_tools_loop", b)
    }

    @Test
    fun `parallel calls get one result each, with id and name, errors marked`() {
        val c1 = """{"type":"function_call","id":"fc_1","name":"get_time","arguments":{}}"""
        val c2 = """{"type":"function_call","id":"fc_2","name":"list_dir","arguments":{"path":"docs"}}"""
        val messages =
            listOf(
                LlmMessage.user("Both"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("", "c2lnLUI=", replay(thoughtB)),
                        LlmPart.ToolCall("fc_1", "get_time", "{}", replay(c1)),
                        LlmPart.ToolCall("fc_2", "list_dir", """{"path":"docs"}""", replay(c2))
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(LlmPart.ToolResult("fc_1", "12:00", false), LlmPart.ToolResult("fc_2", "No folder", true))
                )
            )
        assertGolden("gemini_parallel_calls", body(request(messages, tools = listOf(getTime, listDir))))
    }

    @Test
    fun `a plain chat sends every earlier thought back too`() {
        val messages = listOf(LlmMessage.user("Tidy?"), answer(), LlmMessage.user("Sure?"), answer())
        assertGolden("gemini_plain_replay", body(request(messages + LlmMessage.user("Thanks"))))
    }

    @Test
    fun `another model's or format's history goes flat, without thoughts`() {
        val tail = LlmMessage.user("Thanks")
        val other = toolTurn("gemini-4-neon") + answer("gemini-4-neon") + tail
        val b = body(request(other, tools = listOf(listDir)))
        assertGolden("gemini_replay_other_model", b)
        val compatible = toolTurn(format = ApiFormat.OPENAI_CHAT) + answer(format = ApiFormat.OPENAI_CHAT) + tail
        assertThat(body(request(compatible, tools = listOf(listDir))).input()).isEqualTo(b.input())
    }

    @Test
    fun `without replayed thinking the same model gets flat text, calls included`() {
        val messages = toolTurn() + answer() + LlmMessage.user("Thanks")
        val b = body(request(messages, tools = listOf(listDir), replayThinking = false))
        assertGolden("gemini_flat_same_model", b)
        assertThat(b.toString()).doesNotContain("signature")
        assertThat(b.toString()).doesNotContain("fc_A")
    }

    @Test
    fun `a stopped reply keeps its finished thought and sends its text as a new step`() {
        val stopped =
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(LlmPart.Thinking("", "c2lnLUI=", replay(thoughtB)), LlmPart.Text("Nothing to"))
            )
        // Thoughts without a signature are of no use to Google.
        val unsigned =
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(LlmPart.Thinking("Hm.", null, replay("""{"type":"thought"}""")), LlmPart.Text("Go on."))
            )
        val messages =
            listOf(LlmMessage.user("Tidy?"), stopped, LlmMessage.user("And?"), unsigned, LlmMessage.user("Well?"))
        assertGolden("gemini_stopped_reply", body(request(messages)))
    }

    @Test
    fun `cited pieces join without a gap, other flat texts with a blank line, and neighbours share a step`() {
        val claude = { json: String -> replay(json, "claude-sonnet-5-5", ApiFormat.ANTHROPIC_MESSAGES) }
        val messages =
            listOf(
                LlmMessage.user("When?"),
                LlmMessage.user("Exactly?"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.ServerToolCall("s1", "web_search", "{}", "[Searched the web: x]", claude("{}")),
                        LlmPart.ServerToolResult("s1", "web_search", "[Results: y]", claude("{}")),
                        LlmPart.Text("On ", claude("{}")),
                        LlmPart.Text("Monday.", claude("{}"))
                    )
                ),
                LlmMessage.assistant("At noon."),
                LlmMessage.user("Thanks")
            )
        val steps = body(request(messages)).input().map { it.jsonObject }
        assertThat(steps.map { it["type"] })
            .containsExactly(JsonPrimitive("user_input"), JsonPrimitive("model_output"), JsonPrimitive("user_input"))
            .inOrder()
        assertThat(steps[0]["content"]!!.jsonArray).hasSize(2)
        assertThat(steps[1]["content"]!!.jsonArray.single().jsonObject["text"])
            .isEqualTo(JsonPrimitive("[Searched the web: x]\n\n[Results: y]\n\nOn Monday.\n\nAt noon."))
    }

    @Test
    fun `images go as base64 data in their place`() {
        val message =
            LlmMessage(
                LlmRole.USER,
                listOf(LlmPart.Image("image/png", "iVBORw0KGgo="), LlmPart.Text("What is this?"))
            )
        assertGolden("gemini_image", body(request(listOf(message))))
    }

    @Test
    fun `Google Search is never asked for`() {
        val b = body(request(tools = listOf(listDir)).copy(webSearch = WebSearchSpec(5, "Europe/Berlin")))
        assertThat(b["tools"]!!.jsonArray).hasSize(1)
        assertThat(b.toString()).doesNotContain("search")
        assertThat(body(request().copy(webSearch = WebSearchSpec(5, "Europe/Berlin")))["tools"]).isNull()
    }

    @Test
    fun `a text stream gives the summary, the answer and usage that counts thinking as output`() = runTest {
        val events = stream("gemini_text.sse")
        assertThat(events.first()).isEqualTo(StreamEvent.Started("v1_text", helium))
        // A blank line only where a headline would stick to the text before it.
        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text })
            .isEqualTo(
                "**Greeting back**\n\nA short, friendly hello fits.\n\n**Keeping it short**\n\nOne sentence is enough."
            )
        assertThat(events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") { it.text })
            .isEqualTo("Hello there!")
        val thinking = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        // The signature is the encrypted thought itself: it is kept once, in the raw step.
        assertThat(thinking.signature).isNull()
        assertThat(thinking.replay!!.apiFormat).isEqualTo(ApiFormat.GEMINI_INTERACTIONS)
        assertThat(thinking.replay.modelId).isEqualTo(helium)
        // The raw thought holds the summary items as they came, without the blank line added for reading.
        assertThat(thinking.replay.json).isEqualTo(
            """{"type":"thought","summary":[{"type":"text","text":"**Greeting back**\n\n"},""" +
                """{"text":"A short, friendly hello fits.","type":"text"},""" +
                """{"text":"**Keeping it short**\n\nOne sentence is enough.","type":"text"}],"signature":"c2lnLTE="}"""
        )
        val end = events.filterIsInstance<StreamEvent.TextBlockEnd>().single()
        assertThat(end.citations).isEmpty()
        assertThat(end.replay!!.json)
            .isEqualTo("""{"type":"model_output","content":[{"type":"text","text":"Hello there!"}]}""")
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(done.usage).isEqualTo(TokenUsage(62, 468, cacheReadTokens = 0, reasoningTokens = 297))
    }

    @Test
    fun `a headline that comes in pieces stays whole`() {
        val state = GeminiInteractionsAdapter.StreamState(helium)
        state.onEvent("step.start", parseJsonOrNull("""{"index":0,"step":{"type":"thought"}}""").obj()!!)
        val shown =
            listOf("**Reading the", " request", "**", " One table.", "**Writing", "** Done.").flatMap { piece ->
                val delta = """{"type":"thought_summary","content":{"type":"text","text":"$piece"}}"""
                state.onEvent("step.delta", parseJsonOrNull("""{"index":0,"delta":$delta}""").obj()!!)
            }
        assertThat(shown.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text })
            .isEqualTo("**Reading the request** One table.\n\n**Writing** Done.")
    }

    @Test
    fun `a call keeps its signature and unknown fields, and a thought may be only a signature`() = runTest {
        val events = stream("gemini_tool.sse")
        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>()).isEmpty()
        assertThat(events.filterIsInstance<StreamEvent.ThinkingComplete>().single().replay!!.json)
            .isEqualTo("""{"type":"thought","signature":"c2lnLUE="}""")
        assertThat(events.filterIsInstance<StreamEvent.ToolCallStart>().single())
            .isEqualTo(StreamEvent.ToolCallStart(1, "fc_A", "list_dir"))
        assertThat(events.filterIsInstance<StreamEvent.ToolCallDelta>().joinToString("") { it.argumentsDelta })
            .isEqualTo("""{"path":"."}""")
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(call.argumentsJson).isEqualTo("""{"path":"."}""")
        assertThat(call.replay!!.json).isEqualTo(
            """{"id":"fc_A","type":"function_call","name":"list_dir","arguments":{"path":"."},""" +
                """"signature":"c2lnLUNBTEw=","future_field":7}"""
        )
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.TOOL_USE)
        assertThat(done.usage).isEqualTo(TokenUsage(138, 161, cacheReadTokens = 0, reasoningTokens = 141))
    }

    @Test
    fun `parallel calls keep their own arguments, whole or missing`() = runTest {
        val events = stream("gemini_parallel.sse")
        val calls = events.filterIsInstance<StreamEvent.ToolCallComplete>()
        assertThat(calls.map { it.id }).containsExactly("fc_1", "fc_2").inOrder()
        assertThat(calls.map { it.argumentsJson }).containsExactly("{}", """{"path":"docs"}""").inOrder()
        assertThat(calls.map { it.index }).containsExactly(1, 2).inOrder()
        assertThat((events.last() as StreamEvent.Completed).usage!!.cacheReadTokens).isEqualTo(8_192)
    }

    @Test
    fun `unknown steps, deltas and events are skipped, and an unsigned thought is only shown`() = runTest {
        val events = stream("gemini_unknown_steps.sse")
        val thinking = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        assertThat(thinking).isEqualTo(StreamEvent.ThinkingComplete(null, null))
        assertThat(events.filterIsInstance<StreamEvent.ServerToolStart>()).isEmpty()
        assertThat(events.filterIsInstance<StreamEvent.TextBlockEnd>().single().citations).isEmpty()
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
    }

    @Test
    fun `a reply that ran into the limit ends its open steps`() = runTest {
        val events = stream("gemini_incomplete.sse")
        assertThat(events.filterIsInstance<StreamEvent.TextDelta>()).isEmpty()
        assertThat(events.filterIsInstance<StreamEvent.ThinkingComplete>().single().replay).isNull()
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.MAX_TOKENS)
        // A call cut off in its arguments: reported as it is, but never sent back raw.
        val state = GeminiInteractionsAdapter.StreamState(helium)
        fun on(json: String) = parseJsonOrNull(json).obj()!!.let { state.onEvent(it.str("event_type"), it) }
        on("""{"event_type":"step.start","index":0,"step":$callA}""")
        on("""{"event_type":"step.delta","index":0,"delta":{"type":"arguments_delta","arguments":"{\"path\": \"do"}}""")
        val end = on("""{"event_type":"interaction.completed","interaction":{"status":"incomplete"}}""")
        val call = end.first() as StreamEvent.ToolCallComplete
        assertThat(call.argumentsJson).isEqualTo("""{"path": "do""")
        assertThat(call.replay).isNull()
        assertThat(end.last()).isEqualTo(StreamEvent.Completed(StopReason.MAX_TOKENS, null))
    }

    @Test
    fun `an interaction without a known status still ends`() {
        fun end(status: String): StreamEvent {
            val data = parseJsonOrNull("""{"interaction":{"status":"$status"}}""").obj()!!
            return GeminiInteractionsAdapter.StreamState(helium).onEvent("interaction.completed", data).last()
        }
        assertThat(end("requires_continuation")).isEqualTo(StreamEvent.Completed(StopReason.MAX_TOKENS, null))
        assertThat(end("budget_exceeded")).isEqualTo(StreamEvent.Completed(StopReason.UNKNOWN, null))
    }

    @Test
    fun `failed interactions, error events and broken streams are errors`() = runTest {
        assertThat(failure("gemini_failed.sse")).isInstanceOf(LlmError.ContentFiltered::class.java)
        assertThat(failure("gemini_error.sse")).isInstanceOf(LlmError.ServerError::class.java)
        assertThat((failure("gemini_truncated.sse") as LlmError.Network).kind).isEqualTo(NetKind.INTERRUPTED)
    }

    @Test
    fun `the model list follows its pages and leaves other kinds of models out`() = runTest {
        val rec =
            LlmTestSupport.Recorder { request ->
                val page = if (request.url.parameters["pageToken"] == null) 1 else 2
                respond(
                    fixture("gemini_models_$page.json"),
                    HttpStatusCode.OK,
                    headersOf("Content-Type", "application/json")
                )
            }
        val models = GeminiInteractionsAdapter(
            rec.client
        ).listModels(ResolvedProvider(gemini(), LlmTestSupport.FAKE_KEY))
        assertThat(models.map { it.id }).containsExactly(helium, "gemini-3.5-flash-lite").inOrder()
        assertThat(models.first().displayName).isEqualTo("Gemini Helium")
        assertThat(models.map { it.contextWindow }.distinct()).containsExactly(1_048_576)
        assertThat(models.map { it.maxOutput }.distinct()).containsExactly(65_536)
        assertThat(rec.requests).hasSize(2)
        assertThat(rec.requests.last().url.parameters["pageToken"]).isEqualTo("page/2=")
        assertThat(rec.requests.first().url.encodedPath).isEqualTo("/v1beta/models")
    }

    private fun gemini() = provider(
        ApiFormat.GEMINI_INTERACTIONS,
        "https://generativelanguage.googleapis.com/v1beta",
        AuthScheme.X_GOOG_API_KEY
    )

    private suspend fun stream(name: String): List<StreamEvent> {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture(name)))
        return GeminiInteractionsAdapter(rec.client).stream(target(gemini(), model(helium, caps)), request()).toList()
    }

    private suspend fun failure(name: String): Throwable? = runCatching { stream(name) }.exceptionOrNull()
}
