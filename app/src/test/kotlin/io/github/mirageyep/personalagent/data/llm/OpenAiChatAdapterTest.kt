package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.FAKE_KEY
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiChatAdapter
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
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningDialect
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class OpenAiChatAdapterTest {
    private val openAiOptions = ProviderOptions(systemRole = "developer", maxTokensField = "max_completion_tokens")
    private val reasoningCaps =
        ModelCapabilities(
            vision = true,
            tools = true,
            reasoning = true,
            reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
        )

    private fun request(
        effort: ReasoningEffort? = null,
        messages: List<LlmMessage> =
            listOf(LlmMessage.user("Hi"), LlmMessage.assistant("Hello!"), LlmMessage.user("Tell me a joke")),
        temperature: Double? = null,
        includeThinking: Boolean = true,
        modelId: String = "gpt-6.2-sol"
    ) = ChatRequest(modelId, "You are Cupcake.", messages, 4_096, temperature, effort, includeThinking)

    private fun body(req: ChatRequest, options: ProviderOptions, caps: ModelCapabilities = reasoningCaps) =
        OpenAiChatAdapter.buildBody(model(req.modelId, caps), options, req)

    @Test
    fun `openai preset uses developer role, max_completion_tokens, stream usage and reasoning_effort`() {
        assertGolden(
            "openai_basic",
            body(
                request(ReasoningEffort.HIGH, temperature = 0.5),
                openAiOptions,
                reasoningCaps.copy(temperature = false)
            )
        )
    }

    @Test
    fun `generic compatible server gets system role, max_tokens, temperature and no stream_options when disabled`() {
        val options = ProviderOptions(sendStreamUsage = false, reasoningDialect = ReasoningDialect.NONE)
        assertGolden(
            "openai_compat_plain",
            body(request(ReasoningEffort.HIGH, temperature = 0.5, modelId = "llama4"), options, ModelCapabilities())
        )
    }

    @Test
    fun `openrouter dialect uses the reasoning object`() {
        val options = ProviderOptions(reasoningDialect = ReasoningDialect.OPENROUTER)
        assertThat(
            body(request(ReasoningEffort.LOW), options)["reasoning"].toString()
        ).isEqualTo("""{"effort":"low"}""")
        assertThat(
            body(request(includeThinking = false), options)["reasoning"].toString()
        ).isEqualTo("""{"exclude":true}""")
        assertThat(
            body(
                request(ReasoningEffort.NONE),
                options,
                reasoningCaps.copy(canDisableReasoning = true)
            )["reasoning"].toString()
        )
            .isEqualTo("""{"enabled":false}""")
    }

    @Test
    fun `unsupported efforts and none on models that cannot disable reasoning are not sent`() {
        assertThat(body(request(ReasoningEffort.MAX), openAiOptions).keys).doesNotContain("reasoning_effort")
        assertThat(
            body(request(ReasoningEffort.NONE), openAiOptions, reasoningCaps.copy(canDisableReasoning = false)).keys
        )
            .doesNotContain("reasoning_effort")
        assertThat(
            body(
                request(ReasoningEffort.NONE),
                openAiOptions,
                reasoningCaps.copy(canDisableReasoning = true)
            )["reasoning_effort"]
        )
            .isEqualTo(JsonPrimitive("none"))
    }

    @Test
    fun `levels chosen for a model are sent by their API names`() {
        val caps = reasoningCaps.copy(reasoningEfforts = listOf(ReasoningEffort.MINIMAL, ReasoningEffort.XHIGH))
        assertThat(body(request(ReasoningEffort.MINIMAL), openAiOptions, caps)["reasoning_effort"])
            .isEqualTo(JsonPrimitive("minimal"))
        assertThat(body(request(ReasoningEffort.XHIGH), openAiOptions, caps)["reasoning_effort"])
            .isEqualTo(JsonPrimitive("xhigh"))
        // Any value set on the model's page is sent as it is.
        val auto = caps.copy(reasoningEfforts = listOf(ReasoningEffort.AUTO, ReasoningEffort.of("thinking")!!))
        assertThat(body(request(ReasoningEffort.AUTO), openAiOptions, auto)["reasoning_effort"])
            .isEqualTo(JsonPrimitive("auto"))
        assertThat(
            body(
                request(ReasoningEffort.of("thinking")),
                ProviderOptions(reasoningDialect = ReasoningDialect.OPENROUTER),
                auto
            )[
                "reasoning"
            ].toString()
        ).isEqualTo("""{"effort":"thinking"}""")
        // A level left out on the model's page is not sent.
        assertThat(body(request(ReasoningEffort.HIGH), openAiOptions, caps).keys).doesNotContain("reasoning_effort")
        // "none" offered on the page is sent even when the model was not known to take it.
        val off = caps.copy(
            reasoningEfforts = listOf(ReasoningEffort.NONE, ReasoningEffort.LOW),
            canDisableReasoning = false
        )
        assertThat(body(request(ReasoningEffort.NONE), openAiOptions, off)["reasoning_effort"])
            .isEqualTo(JsonPrimitive("none"))
    }

    @Test
    fun `images become data urls and text-only turns stay plain strings`() {
        val msgs =
            listOf(
                LlmMessage(LlmRole.USER, listOf(LlmPart.Text("What is this?"), LlmPart.Image("image/jpeg", "/9j/4AAQ")))
            )
        assertGolden("openai_image", body(request(messages = msgs), openAiOptions))
    }

    @Test
    fun `replay rule for tool calls and thinking is never sent back`() {
        val same = ProviderReplay(ApiFormat.OPENAI_CHAT, "gpt-6.2-sol", "{}")
        val msgs =
            listOf(
                LlmMessage.user("Weather?"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("secret plan", null, null),
                        LlmPart.ToolCall("call_1", "get_weather", """{"city":"Paris"}""", same)
                    )
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("call_1", "18°C", false)))
            )
        val sameModel = body(request(messages = msgs), openAiOptions)
        assertGolden("openai_replay_same_model", sameModel)
        assertThat(sameModel.toString()).doesNotContain("secret plan")
        val other = body(request(messages = msgs, modelId = "gpt-6-luna"), openAiOptions).toString()
        assertThat(other).doesNotContain("tool_call_id")
        assertThat(other).contains("[Called tool get_weather")
    }

    @Test
    fun `text stream with final usage chunk`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("openai_text_usage.sse")))
        val p = provider(ApiFormat.OPENAI_CHAT, options = openAiOptions)
        val events = OpenAiChatAdapter(
            rec.client
        ).stream(target(p, model("gpt-6.2-sol", reasoningCaps)), request()).toList()
        val usage = TokenUsage(inputTokens = 120, outputTokens = 30, cacheReadTokens = 100, reasoningTokens = 20)
        assertThat(events)
            .containsExactly(
                StreamEvent.Started("chatcmpl-1", "gpt-6.2-sol"),
                StreamEvent.TextDelta("Hel"),
                StreamEvent.TextDelta("lo"),
                StreamEvent.UsageUpdate(usage),
                StreamEvent.Completed(StopReason.END_TURN, usage)
            ).inOrder()
        val req = rec.requests.single()
        assertThat(req.url.toString()).isEqualTo("https://api.openai.com/v1/chat/completions")
        assertThat(req.headers["Authorization"]).isEqualTo("Bearer $FAKE_KEY")
    }

    @Test
    fun `deepseek reasoning_content becomes thinking and the length finish maps`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("deepseek_reasoning.sse")))
        val p = provider(ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com")
        val events = OpenAiChatAdapter(
            rec.client
        ).stream(target(p, model("deepseek-flash", reasoningCaps)), request(modelId = "deepseek-flash")).toList()
        assertThat(
            events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") {
                it.text
            }
        ).isEqualTo("Thinking...")
        val thinkingDone = events.indexOfFirst { it is StreamEvent.ThinkingComplete }
        val firstText = events.indexOfFirst { it is StreamEvent.TextDelta }
        assertThat(thinkingDone).isLessThan(firstText)
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.MAX_TOKENS)
        assertThat(done.usage!!.cacheReadTokens).isEqualTo(32)
        assertThat(done.usage.reasoningTokens).isEqualTo(30)
        assertThat(rec.requests.single().url.toString()).isEqualTo("https://api.deepseek.com/chat/completions")
    }

    @Test
    fun `openrouter keep-alive comments, reasoning and reported cost`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("openrouter_reasoning_cost.sse")))
        val p =
            provider(
                ApiFormat.OPENAI_CHAT,
                baseUrl = "https://openrouter.ai/api/v1",
                options = ProviderOptions(reasoningDialect = ReasoningDialect.OPENROUTER)
            )
        val events = OpenAiChatAdapter(
            rec.client
        ).stream(target(p, model("anthropic/claude-sonnet-5-5", reasoningCaps)), request()).toList()
        assertThat(events).contains(StreamEvent.ThinkingDelta("Hmm."))
        assertThat(events).contains(StreamEvent.TextDelta("Hi!"))
        assertThat((events.last() as StreamEvent.Completed).usage!!.reportedCostUsd).isEqualTo(0.000123)
    }

    @Test
    fun `tool call fragments are assembled`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("openai_tool_calls.sse")))
        val events = OpenAiChatAdapter(
            rec.client
        ).stream(target(provider(ApiFormat.OPENAI_CHAT), model("gpt-6.2-sol", reasoningCaps)), request()).toList()
        assertThat(events).contains(StreamEvent.ToolCallStart(0, "call_abc", "get_weather"))
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(call.argumentsJson).isEqualTo("""{"city":"Paris"}""")
        assertThat(call.replay!!.apiFormat).isEqualTo(ApiFormat.OPENAI_CHAT)
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.TOOL_USE)
    }

    @Test
    fun `in-band errors throw, a missing DONE after a finish reason is fine, a cut stream is not`() = runTest {
        val t =
            target(
                provider(ApiFormat.OPENAI_CHAT, auth = AuthScheme.NONE),
                model("llama4", ModelCapabilities()),
                key = null
            )
        val err = LlmTestSupport.Recorder(sseResponder(fixture("openai_inband_error.sse")))
        assertThat(runCatching { OpenAiChatAdapter(err.client).stream(t, request()).toList() }.exceptionOrNull())
            .isInstanceOf(LlmError.ServerError::class.java)

        val noDone = LlmTestSupport.Recorder(sseResponder(fixture("ollama_no_done.sse")))
        val events = OpenAiChatAdapter(noDone.client).stream(t, request()).toList()
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(noDone.requests.single().headers["Authorization"]).isNull()

        val cut = LlmTestSupport.Recorder(sseResponder(fixture("openai_truncated.sse")))
        val e = runCatching { OpenAiChatAdapter(cut.client).stream(t, request()).toList() }.exceptionOrNull()
        assertThat((e as LlmError.Network).kind).isEqualTo(NetKind.INTERRUPTED)
    }

    @Test
    fun `404 on chat is mapped to not found`() = runTest {
        val rec = LlmTestSupport.Recorder {
            respond(
                """{"error":{"message":"The model `x` does not exist","code":"model_not_found"}}""",
                HttpStatusCode.NotFound
            )
        }
        val e = runCatching {
            OpenAiChatAdapter(rec.client).stream(target(provider(ApiFormat.OPENAI_CHAT)), request()).toList()
        }.exceptionOrNull()
        assertThat(e).isInstanceOf(LlmError.NotFound::class.java)
    }

    @Test
    fun `model lists - plain ids and openrouter metadata with per-token prices`() = runTest {
        val plain = LlmTestSupport.Recorder { respond(fixture("openai_models.json"), HttpStatusCode.OK) }
        val ids = OpenAiChatAdapter(
            plain.client
        ).listModels(ResolvedProvider(provider(ApiFormat.OPENAI_CHAT), FAKE_KEY))
        assertThat(ids.map { it.id }).containsExactly("gpt-6.2-sol", "gpt-6-luna")
        assertThat(ids[0].capabilities).isNull()
        assertThat(plain.requests.single().url.toString()).isEqualTo("https://api.openai.com/v1/models")

        val or = LlmTestSupport.Recorder { respond(fixture("openrouter_models.json"), HttpStatusCode.OK) }
        val models = OpenAiChatAdapter(
            or.client
        ).listModels(
            ResolvedProvider(provider(ApiFormat.OPENAI_CHAT, baseUrl = "https://openrouter.ai/api/v1"), FAKE_KEY)
        )
        val sonnet = models[0]
        assertThat(sonnet.displayName).isEqualTo("Anthropic: Claude Sonnet 5.5")
        assertThat(sonnet.contextWindow).isEqualTo(1_000_000)
        assertThat(sonnet.maxOutput).isEqualTo(128_000)
        val price = sonnet.pricing!!
        assertThat(price.inputPerMTok).isWithin(1e-9).of(2.0)
        assertThat(price.outputPerMTok).isWithin(1e-9).of(10.0)
        assertThat(price.cacheReadPerMTok).isWithin(1e-9).of(0.1)
        assertThat(price.cacheWritePerMTok).isWithin(1e-9).of(2.5)
        assertThat(sonnet.capabilities?.vision).isTrue()
        assertThat(sonnet.capabilities?.tools).isTrue()
        assertThat(sonnet.capabilities?.reasoning).isTrue()
        assertThat(sonnet.capabilities?.temperature).isFalse()
        val free = models[1]
        assertThat(free.pricing).isEqualTo(ModelPricing(0.0, 0.0, null, null))
        assertThat(free.capabilities?.vision).isFalse()
    }

    @Test
    fun `deepseek lists say which models read images and leave the rest open`() = runTest {
        val rec = LlmTestSupport.Recorder { respond(fixture("deepseek_models.json"), HttpStatusCode.OK) }
        val p = provider(ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com")
        val (flash, pro) = OpenAiChatAdapter(rec.client).listModels(ResolvedProvider(p, FAKE_KEY))
        assertThat(listOf(flash.vision, pro.vision)).containsExactly(true, false).inOrder()
        assertThat(flash.capabilities).isNull() // nothing about tools, so the bundled data still counts
        assertThat(flash.contextWindow to flash.maxOutput).isEqualTo(1_048_576 to 393_216)
    }

    @Test
    fun `extra body merges last`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("openai_text_usage.sse")))
        val p =
            provider(
                ApiFormat.OPENAI_CHAT,
                extraBody = JsonObject(mapOf("usage" to JsonObject(mapOf("include" to JsonPrimitive(true)))))
            )
        OpenAiChatAdapter(rec.client).stream(target(p, model("gpt-6.2-sol", reasoningCaps)), request()).toList()
        assertThat(rec.lastBody["usage"].toString()).isEqualTo("""{"include":true}""")
    }

    private val listDir =
        ToolSpec("list_dir", "List a folder.", """{"type":"object","properties":{"path":{"type":"string"}}}""")

    private fun stream(fixtureName: String, modelId: String, p: Provider = provider(ApiFormat.OPENAI_CHAT)) =
        kotlinx.coroutines.test.runTest {
            val rec = LlmTestSupport.Recorder(sseResponder(fixture(fixtureName)))
            events =
                OpenAiChatAdapter(
                    rec.client
                ).stream(target(p, model(modelId, reasoningCaps)), request(modelId = modelId)).toList()
        }

    private var events: List<StreamEvent> = emptyList()

    /** A DeepSeek tool loop: thinking, a call, its result, then an answer written by another model. */
    private fun deepseekLoop(): List<LlmMessage> {
        val think = ProviderReplay(ApiFormat.OPENAI_CHAT, "deepseek-flash", """{"field":"reasoning_content"}""")
        val call =
            ProviderReplay(
                ApiFormat.OPENAI_CHAT,
                "deepseek-flash",
                """{"id":"call_1","name":"list_dir","arguments":"{}"}"""
            )
        return listOf(
            LlmMessage.user("What is in my project?"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.Thinking("List the folder first.", null, think),
                    LlmPart.ToolCall("call_1", "list_dir", "{}", call)
                )
            ),
            LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("call_1", "./ (1 entry)\nmain.py  1.2 KB", false))),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.Thinking("Other model.", null, think.copy(modelId = "deepseek-v4-pro")),
                    LlmPart.Text("One file: main.py.")
                )
            ),
            LlmMessage.user("Run it.")
        )
    }

    @Test
    fun `deepseek gets its reasoning back on every assistant turn when tools are sent`() {
        val req = request(modelId = "deepseek-flash", messages = deepseekLoop()).copy(tools = listOf(listDir))
        val withTools = OpenAiChatAdapter.buildBody(
            model("deepseek-flash", reasoningCaps),
            ProviderOptions(),
            req,
            replayReasoning = true
        )
        assertGolden("deepseek_tools_reasoning", withTools)
        // Without tools, or when replay is off, nothing is sent back.
        val noTools = OpenAiChatAdapter.buildBody(
            model("deepseek-flash", reasoningCaps),
            ProviderOptions(),
            req.copy(tools = emptyList()),
            true
        )
        assertThat(noTools.toString()).doesNotContain("reasoning_content")
        val off = OpenAiChatAdapter.buildBody(
            model("deepseek-flash", reasoningCaps),
            ProviderOptions(),
            req,
            replayReasoning = false
        )
        assertThat(off.toString()).doesNotContain("reasoning_content")
        val dropped = OpenAiChatAdapter.buildBody(
            model("deepseek-flash", reasoningCaps),
            ProviderOptions(),
            req.copy(replayThinking = false),
            true
        )
        assertThat(dropped.toString()).doesNotContain("List the folder first.")
    }

    @Test
    fun `reasoning replay is automatic for deepseek only, and the option wins`() {
        assertThat(
            OpenAiChatAdapter.replaysReasoning(provider(ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com"))
        ).isTrue()
        assertThat(
            OpenAiChatAdapter.replaysReasoning(provider(ApiFormat.OPENAI_CHAT).copy(presetId = "deepseek"))
        ).isTrue()
        assertThat(OpenAiChatAdapter.replaysReasoning(provider(ApiFormat.OPENAI_CHAT))).isFalse()
        val off =
            provider(
                ApiFormat.OPENAI_CHAT,
                baseUrl = "https://api.deepseek.com",
                options = ProviderOptions(replayReasoning = false)
            )
        assertThat(OpenAiChatAdapter.replaysReasoning(off)).isFalse()
        val on = provider(ApiFormat.OPENAI_CHAT, options = ProviderOptions(replayReasoning = true))
        assertThat(OpenAiChatAdapter.replaysReasoning(on)).isTrue()
    }

    @Test
    fun `deepseek thinking before a tool call is bound to its model`() {
        stream(
            "deepseek_reasoning_tool.sse",
            "deepseek-flash",
            provider(ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com")
        )
        val thinking = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        assertThat(
            thinking.replay
        ).isEqualTo(ProviderReplay(ApiFormat.OPENAI_CHAT, "deepseek-flash", """{"field":"reasoning_content"}"""))
        assertThat(events.indexOf(thinking)).isLessThan(events.indexOfFirst { it is StreamEvent.ToolCallStart })
        assertThat(events.filterIsInstance<StreamEvent.ToolCallComplete>().single().name).isEqualTo("list_dir")
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.TOOL_USE)
    }

    @Test
    fun `gemini's thought signature on a tool call is kept and sent back as received`() {
        stream("gemini_openai_tool_signature.sse", "gemini-3.5-flash")
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(call.replay!!.json).contains("Z2VtaW5pLXNpZw==")
        val msgs =
            listOf(
                LlmMessage.user("Read main.py"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(LlmPart.ToolCall(call.id, call.name, call.argumentsJson, call.replay))
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult(call.id, "     1\tprint('hi')", false)))
            )
        val req = request(modelId = "gemini-3.5-flash", messages = msgs).copy(tools = listOf(listDir))
        assertGolden("gemini_openai_tools_signature", body(req, ProviderOptions()))
        // Another model never sees it.
        val other = body(req.copy(modelId = "gemini-3.5-pro"), ProviderOptions()).toString()
        assertThat(other).doesNotContain("thought_signature")
    }

    @Test
    fun `parallel tool calls with interleaved fragments`() {
        stream("openai_tool_calls_parallel.sse", "gpt-6.2-sol")
        val calls = events.filterIsInstance<StreamEvent.ToolCallComplete>()
        assertThat(calls.map { it.id to it.argumentsJson })
            .containsExactly("call_a" to """{"path":"a.py"}""", "call_b" to """{"path":"src"}""").inOrder()
    }

    @Test
    fun `a whole tool call in one chunk, without index, finished with stop and no DONE`() {
        stream("ollama_tool_calls_stop.sse", "qwen3")
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(
            listOf(call.id, call.name, call.argumentsJson)
        ).containsExactly("call_q1", "list_dir", """{"path":"."}""").inOrder()
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
    }

    @Test
    fun `a tool loop request`() {
        val call =
            ProviderReplay(
                ApiFormat.OPENAI_CHAT,
                "gpt-6.2-sol",
                """{"id":"call_1","name":"list_dir","arguments":"{}"}"""
            )
        val msgs =
            listOf(
                LlmMessage.user("Tidy my project"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Text("Looking."),
                        LlmPart.ToolCall("call_1", "list_dir", "{}", call),
                        LlmPart.ToolCall("call_2", "read_file", """{"path":"x"}""", call)
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(
                        LlmPart.ToolResult("call_1", "./ (0 entries)", false),
                        LlmPart.ToolResult("call_2", "Error: x was not found.", true)
                    )
                )
            )
        assertGolden("openai_tools_loop", body(request(messages = msgs).copy(tools = listOf(listDir)), openAiOptions))
    }
}
