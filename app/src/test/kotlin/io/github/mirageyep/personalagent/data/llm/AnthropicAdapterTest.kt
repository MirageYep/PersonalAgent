package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.FAKE_KEY
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.claudeCaps
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ChatStart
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
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeStringUtf8
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertThrows
import org.junit.Test

class AnthropicAdapterTest {
    private val history =
        listOf(
            LlmMessage.user("Hi"),
            LlmMessage.assistant("Hello! How can I help?"),
            LlmMessage.user("What's the weather in Paris?")
        )

    private fun request(
        modelId: String = "claude-sonnet-5-5",
        effort: ReasoningEffort? = null,
        messages: List<LlmMessage> = history,
        temperature: Double? = null,
        includeThinking: Boolean = true
    ) = ChatRequest(
        modelId = modelId,
        system = "You are Cupcake.",
        messages = messages,
        maxOutputTokens = 16_000,
        temperature = temperature,
        reasoningEffort = effort,
        includeThinking = includeThinking
    )

    private fun body(
        req: ChatRequest,
        caps: ModelCapabilities = claudeCaps(canDisable = false),
        options: ProviderOptions = ProviderOptions()
    ) = AnthropicAdapter.buildBody(model(req.modelId, caps), options, req)

    @Test
    fun `basic body with adaptive summarized thinking and no sampling parameters`() {
        val b = body(request(effort = ReasoningEffort.HIGH, temperature = 0.7))
        assertGolden("anthropic_basic", b)
        assertThat(b.keys).containsNoneOf("temperature", "top_p", "top_k")
    }

    @Test
    fun `effort none on a model that cannot disable thinking uses the lowest effort`() {
        assertGolden("anthropic_effort_none_opus", body(request("claude-opus-5-5", ReasoningEffort.NONE)))
    }

    @Test
    fun `effort none on haiku 5_5 disables thinking`() {
        assertGolden(
            "anthropic_effort_none_haiku",
            body(request("claude-haiku-5-5", ReasoningEffort.NONE), claudeCaps(canDisable = true))
        )
    }

    @Test
    fun `offering none on the model's page does not count as the lowest effort`() {
        val caps = claudeCaps(
            canDisable = false
        ).copy(reasoningEfforts = listOf(ReasoningEffort.NONE, ReasoningEffort.MEDIUM))
        val b = body(request("claude-opus-5-5", ReasoningEffort.NONE), caps)
        assertThat(b["output_config"].toString()).isEqualTo("""{"effort":"medium"}""")
        assertThat(b["thinking"].toString()).contains("adaptive")
    }

    @Test
    fun `hidden thinking asks for omitted display, older models get no display field`() {
        assertThat(body(request(includeThinking = false))["thinking"].toString()).contains("\"omitted\"")
        val old = body(request("claude-opus-4-6"))
        assertThat(old["thinking"].toString()).doesNotContain("display")
    }

    @Test
    fun `models without adaptive thinking get no thinking fields`() {
        val b =
            body(request("claude-haiku-4-5", ReasoningEffort.HIGH), ModelCapabilities(vision = true, reasoning = true))
        assertThat(b.keys).containsNoneOf("thinking", "output_config")
    }

    @Test
    fun `temperature only with the 2023-06-01 version, a capable model and thinking off`() {
        val compat = ProviderOptions(anthropicVersion = "2023-06-01")
        val plain = ModelCapabilities(temperature = true)
        assertThat(body(request(temperature = 0.3), plain, compat)["temperature"]).isEqualTo(JsonPrimitive(0.3))
        assertThat(body(request(temperature = 0.3), plain, ProviderOptions())["temperature"]).isNull()
        assertThat(
            body(request(temperature = 0.3), claudeCaps(false).copy(temperature = true), compat)["temperature"]
        ).isNull()
    }

    @Test
    fun `images, tools and stop sequences map to anthropic blocks`() {
        val msgs =
            listOf(
                LlmMessage(
                    LlmRole.USER,
                    listOf(LlmPart.Text("What is this?"), LlmPart.Image("image/png", "iVBORw0KGgo="))
                )
            )
        val req =
            request(messages = msgs).copy(
                tools = listOf(
                    ToolSpec(
                        "get_weather",
                        "Weather by city",
                        """{"type":"object","properties":{"city":{"type":"string"}}}"""
                    )
                ),
                stop = listOf("END")
            )
        assertGolden("anthropic_image_tools", body(req))
    }

    @Test
    fun `replay rule resends thinking and tool calls only to the same format and model`() {
        val sig =
            ProviderReplay(
                ApiFormat.ANTHROPIC_MESSAGES,
                "claude-opus-5-5",
                """{"type":"thinking","thinking":"Plan","signature":"c2ln"}"""
            )
        val call = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-opus-5-5", "{}")
        val msgs =
            listOf(
                LlmMessage.user("Weather?"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("Plan", "c2ln", sig),
                        LlmPart.Text("Checking."),
                        LlmPart.ToolCall("toolu_1", "get_weather", """{"city":"Paris"}""", call)
                    )
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("toolu_1", "18°C", false))),
                LlmMessage.user("Thanks")
            )
        // The tool loop of the current turn gets its thinking back.
        assertGolden("anthropic_replay_same_model", body(request("claude-opus-5-5", messages = msgs.dropLast(1))))
        // After the next user message it is an earlier turn: its thinking is left out, the tool call stays.
        val later = body(request("claude-opus-5-5", messages = msgs))
        assertGolden("anthropic_thinking_earlier_turn_dropped", later)
        assertThat(later.toString()).doesNotContain("c2ln")
        assertThat(later.toString()).contains("tool_use")
        assertGolden("anthropic_replay_other_model", body(request("claude-sonnet-5-5", messages = msgs)))
        val stripped = body(request("claude-opus-5-5", messages = msgs).copy(replayThinking = false)).toString()
        assertThat(stripped).doesNotContain("c2ln")
        assertThat(stripped).contains("tool_use")
    }

    @Test
    fun `endpoint does not double v1`() {
        assertThat(
            AnthropicAdapter.endpoint("https://api.anthropic.com", "messages")
        ).isEqualTo("https://api.anthropic.com/v1/messages")
        assertThat(AnthropicAdapter.endpoint("https://api.deepseek.com/anthropic/", "messages"))
            .isEqualTo("https://api.deepseek.com/anthropic/v1/messages")
        assertThat(
            AnthropicAdapter.endpoint("https://proxy.example.com/v1/", "models")
        ).isEqualTo("https://proxy.example.com/v1/models")
    }

    @Test
    fun `text stream maps events and cumulative usage, ignoring ping and unknown events`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_text.sse")))
        val events = AnthropicAdapter(rec.client).stream(target(), request()).toList()
        val usageIn = TokenUsage(inputTokens = 125, outputTokens = 1, cacheReadTokens = 100, cacheWriteTokens = 0)
        assertThat(events)
            .containsExactly(
                StreamEvent.Started("msg_01Text", "claude-sonnet-5-5"),
                StreamEvent.UsageUpdate(usageIn),
                StreamEvent.TextDelta("Hello"),
                StreamEvent.TextDelta(" there!"),
                StreamEvent.TextBlockEnd(emptyList(), null),
                StreamEvent.UsageUpdate(usageIn.copy(outputTokens = 12)),
                StreamEvent.Completed(StopReason.END_TURN, usageIn.copy(outputTokens = 12))
            ).inOrder()

        val req = rec.requests.single()
        assertThat(req.url.toString()).isEqualTo("https://api.anthropic.com/v1/messages")
        assertThat(req.headers["x-api-key"]).isEqualTo(FAKE_KEY)
        assertThat(req.headers["anthropic-version"]).isEqualTo("2026-10-21")
        assertThat(req.headers["Accept"]).isEqualTo("text/event-stream")
        assertThat(req.headers["Authorization"]).isNull()
        assertThat(rec.lastBody["stream"]).isEqualTo(JsonPrimitive(true))
    }

    @Test
    fun `thinking with signature and a tool call are completed with replay data`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_thinking_tool.sse")))
        val events = AnthropicAdapter(
            rec.client
        ).stream(target(model = model("claude-opus-5-5")), request("claude-opus-5-5")).toList()

        assertThat(events.filterIsInstance<StreamEvent.ThinkingDelta>().joinToString("") { it.text })
            .isEqualTo("The user wants the weather. I should call the tool.")
        val thinking = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        assertThat(thinking.signature).isEqualTo("c2lnLXRlc3Q=")
        assertThat(thinking.replay!!.modelId).isEqualTo("claude-opus-5-5")
        assertThat(thinking.replay.json).contains("\"signature\":\"c2lnLXRlc3Q=\"")
        assertThat(events).contains(StreamEvent.ToolCallStart(2, "toolu_01", "get_weather"))
        val call = events.filterIsInstance<StreamEvent.ToolCallComplete>().single()
        assertThat(call.argumentsJson).isEqualTo("""{"city": "Paris"}""")
        assertThat(call.replay!!.json).contains("\"input\":{\"city\":\"Paris\"}")
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.TOOL_USE)
        assertThat(
            done.usage
        ).isEqualTo(TokenUsage(inputTokens = 450, outputTokens = 87, cacheReadTokens = 0, cacheWriteTokens = 50))
    }

    @Test
    fun `redacted thinking is kept whole for replay and refusal maps`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_redacted.sse")))
        val events = AnthropicAdapter(rec.client).stream(target(), request("claude-opus-5-5")).toList()
        val redacted = events.filterIsInstance<StreamEvent.ThinkingComplete>().single()
        assertThat(redacted.replay!!.json).contains("redacted_thinking")
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.REFUSAL)
    }

    @Test
    fun `in-band overloaded error and truncated streams throw`() = runTest {
        val over = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_overloaded.sse")))
        val e1 = runCatching {
            AnthropicAdapter(over.client).stream(target(), request()).toList()
        }.exceptionOrNull()
        assertThat(e1).isInstanceOf(LlmError.Overloaded::class.java)

        val cut = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_truncated.sse")))
        val e2 = runCatching { AnthropicAdapter(cut.client).stream(target(), request()).toList() }.exceptionOrNull()
        assertThat((e2 as LlmError.Network).kind).isEqualTo(NetKind.INTERRUPTED)
    }

    @Test
    fun `http errors are mapped with retry-after`() = runTest {
        val rec =
            LlmTestSupport.Recorder {
                respond(
                    """{"type":"error","error":{"type":"rate_limit_error","message":"Number of request tokens has exceeded your per-minute rate limit"}}""",
                    HttpStatusCode.TooManyRequests,
                    headersOf("retry-after", "4")
                )
            }
        val e = runCatching { AnthropicAdapter(rec.client).stream(target(), request()).toList() }.exceptionOrNull()
        assertThat((e as LlmError.RateLimited).retryAfterMs).isEqualTo(4_000)
        assertThat(e.details.providerCode).isEqualTo("rate_limit_error")
    }

    @Test
    fun `the beta header goes along only with a level, next to one of the provider's own`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_text.sse")))
        val adapter = AnthropicAdapter(rec.client)
        val first = TurnSettings(ReasoningEffort.HIGH, "Cupcake")
        fun changed(now: TurnSettings) = request().copy(
            messages = listOf(LlmMessage.user("Hi").copy(settings = now)),
            start = ChatStart(first, null, null)
        )
        val own = target(provider(headers = listOf(HeaderSpec("anthropic-beta", "own-2026-01-01"))))
        adapter.stream(target(), request()).toList()
        adapter.stream(target(), changed(first.copy(persona = "Ada"))).toList()
        adapter.stream(target(), changed(first.copy(level = ReasoningEffort.LOW))).toList()
        adapter.stream(own, changed(first.copy(level = ReasoningEffort.LOW))).toList()
        val beta = "mid-conversation-output-config-2026-07-01"
        assertThat(rec.requests.map { it.headers.getAll("anthropic-beta").orEmpty().toSet() })
            .containsExactly(emptySet<String>(), emptySet<String>(), setOf(beta), setOf(beta, "own-2026-01-01"))
            .inOrder()
    }

    @Test
    fun `missing key fails before any request, extra and secret headers are sent`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_text.sse")))
        val adapter = AnthropicAdapter(rec.client)
        assertThrows(LlmError.MissingApiKey::class.java) {
            runBlocking { adapter.stream(target(key = null), request()).toList() }
        }
        assertThat(rec.requests).isEmpty()

        val p =
            provider(
                headers = listOf(HeaderSpec("X-Team", "cupcake"), HeaderSpec("X-Proxy-Token", null, secret = true)),
                auth = AuthScheme.BEARER
            )
        adapter.stream(target(p, secretHeaders = mapOf("X-Proxy-Token" to "sk-test-proxy")), request()).toList()
        val h = rec.requests.single().headers
        assertThat(h["Authorization"]).isEqualTo("Bearer $FAKE_KEY")
        assertThat(h["X-Team"]).isEqualTo("cupcake")
        assertThat(h["X-Proxy-Token"]).isEqualTo("sk-test-proxy")
    }

    @Test
    fun `extra body overrides top-level fields`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_text.sse")))
        val p =
            provider(
                extraBody = JsonObject(mapOf("metadata" to JsonObject(mapOf("user_id" to JsonPrimitive("u1")))))
            )
        AnthropicAdapter(rec.client).stream(target(p), request()).toList()
        assertThat(rec.lastBody["metadata"].toString()).contains("u1")
    }

    @Test
    fun `models are listed with capabilities from the api`() = runTest {
        val rec = LlmTestSupport.Recorder {
            respond(
                fixture("anthropic_models.json"),
                HttpStatusCode.OK,
                headersOf("Content-Type", "application/json")
            )
        }
        val models = AnthropicAdapter(rec.client).listModels(ResolvedProvider(provider(), FAKE_KEY))
        assertThat(rec.requests.single().url.toString()).isEqualTo("https://api.anthropic.com/v1/models?limit=1000")
        assertThat(
            models.map {
                it.id
            }
        ).containsExactly("claude-opus-5-5", "claude-haiku-5-5", "claude-haiku-4-5-20251001").inOrder()
        val opus = models[0]
        assertThat(opus.displayName).isEqualTo("Claude Opus 5.5")
        assertThat(opus.contextWindow).isEqualTo(1_000_000)
        assertThat(opus.maxOutput).isEqualTo(128_000)
        assertThat(opus.capabilities?.reasoningEfforts).containsExactlyElementsIn(LlmTestSupport.ALL_EFFORTS)
        assertThat(opus.capabilities?.canDisableReasoning).isFalse()
        assertThat(opus.capabilities?.temperature).isFalse()
        assertThat(models[1].capabilities?.canDisableReasoning).isTrue()
        assertThat(models[2].capabilities?.reasoningEfforts).isEmpty()
        assertThat(models[2].deprecated).isTrue()
    }

    @Test
    fun `cancelling the collector cancels the in-flight call`() {
        val channel = ByteChannel(autoFlush = true)
        val rec = LlmTestSupport.Recorder {
            respond(channel, HttpStatusCode.OK, headersOf("Content-Type", "text/event-stream"))
        }
        val received = Collections.synchronizedList(ArrayList<StreamEvent>())
        runBlocking {
            channel.writeStringUtf8(fixture("anthropic_text.sse").substringBefore("event: content_block_start"))
            val job =
                launch(Dispatchers.Default) {
                    AnthropicAdapter(rec.client).stream(target(), request()).collect {
                        received +=
                            it
                    }
                }
            withTimeout(5_000) { while (received.isEmpty()) delay(10) }
            withTimeout(5_000) { job.cancelAndJoin() }
            assertThat(job.isCancelled).isTrue()
            withTimeout(5_000) { while (!channel.isClosedForWrite) delay(10) }
        }
        assertThat(received.first()).isInstanceOf(StreamEvent.Started::class.java)
    }

    @Test
    fun `a two-step tool loop replays thinking before each step's calls`() {
        fun think(text: String, sig: String) = LlmPart.Thinking(
            text,
            sig,
            ProviderReplay(
                ApiFormat.ANTHROPIC_MESSAGES,
                "claude-sonnet-5-5",
                """{"type":"thinking","thinking":"$text","signature":"$sig"}"""
            )
        )
        val call = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-sonnet-5-5", "{}")
        val msgs =
            listOf(
                LlmMessage.user("Fix the failing test"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        think("Read both.", "c2lnLWE="),
                        LlmPart.Text("Reading the files."),
                        LlmPart.ToolCall("toolu_A", "read_file", """{"path":"main.py"}""", call),
                        LlmPart.ToolCall("toolu_B", "read_file", """{"path":"nope.py"}""", call)
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(
                        LlmPart.ToolResult("toolu_A", "     1\tdef add(a, b): return a - b", false),
                        LlmPart.ToolResult("toolu_B", "Error: nope.py was not found.", true)
                    )
                ),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        think("Fix the sign.", "c2lnLWI="),
                        LlmPart.ToolCall(
                            "toolu_C",
                            "edit_file",
                            """{"path":"main.py","old_text":"a - b","new_text":"a + b"}""",
                            call
                        )
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(LlmPart.ToolResult("toolu_C", "Edited main.py: replaced 1 occurrence (+1 −1 lines).", false))
                )
            )
        val tools =
            listOf(
                ToolSpec(
                    "read_file",
                    "Read a file.",
                    """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
                )
            )
        assertGolden("anthropic_tools_loop", body(request(messages = msgs).copy(tools = tools)))
    }

    @Test
    fun `thinking between parallel tool calls keeps its order and signatures`() = kotlinx.coroutines.test.runTest {
        val rec = LlmTestSupport.Recorder(
            LlmTestSupport.sseResponder(LlmTestSupport.fixture("anthropic_tools_parallel.sse"))
        )
        val events =
            io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter(rec.client)
                .stream(LlmTestSupport.target(LlmTestSupport.provider(), LlmTestSupport.model()), request())
                .toList()
        val kinds = events.mapNotNull {
            when (it) {
                is StreamEvent.ThinkingComplete -> "think:${it.signature}"
                is StreamEvent.ToolCallComplete -> "call:${it.id}:${it.argumentsJson}"
                else -> null
            }
        }
        assertThat(kinds)
            .containsExactly(
                "think:c2lnLWE=",
                "call:toolu_A:{\"path\": \"main.py\"}",
                "think:c2lnLWI=",
                "call:toolu_B:{\"path\": \"test_main.py\"}"
            ).inOrder()
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.TOOL_USE)
    }
}
