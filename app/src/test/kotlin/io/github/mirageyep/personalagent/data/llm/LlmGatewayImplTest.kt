package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.FAKE_KEY
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ChatStart
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import io.github.mirageyep.personalagent.domain.llm.UrlProblem
import io.github.mirageyep.personalagent.domain.llm.begunAnew
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.testing.MemUsage
import java.net.ConnectException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LlmGatewayImplTest {
    private val d = ErrorDetails()
    private val usage = TokenUsage(inputTokens = 1_000, outputTokens = 500)
    private val okEvents =
        listOf(
            StreamEvent.Started("r1", "claude-sonnet-5-5"),
            StreamEvent.ThinkingDelta("hm"),
            StreamEvent.TextDelta("Hi"),
            StreamEvent.TextDelta(" there"),
            StreamEvent.ToolCallComplete(0, "t1", "noop", "{}"),
            StreamEvent.Completed(StopReason.END_TURN, usage)
        )

    /** Each stream call consumes the next script; requests are recorded. */
    private class FakeAdapter(
        override val format: ApiFormat = ApiFormat.ANTHROPIC_MESSAGES,
        scripts: List<Flow<StreamEvent>> = emptyList(),
        private val models: suspend () -> List<RemoteModel> = { emptyList() }
    ) : ChatAdapter {
        private val queue = ArrayDeque(scripts)
        val requests = ArrayList<ChatRequest>()

        override fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent> {
            requests += request
            return queue.removeFirst()
        }

        override suspend fun listModels(provider: ResolvedProvider) = models()

        var embedding: () -> EmbeddingResult = { error("not expected") }

        override suspend fun embed(provider: ResolvedProvider, request: EmbeddingRequest) = embedding()
    }

    private var now = 0L
    private val sleeps = ArrayList<Long>()
    private val usageRepo = MemUsage()

    private fun gateway(adapter: FakeAdapter, lanBlocked: Boolean = false) = LlmGatewayImpl(
        adapters = listOf(adapter),
        lanAccess = { lanBlocked },
        usage = usageRepo,
        clock = Clock { now },
        ids = { "id-${usageRepo.events.size}" },
        sleep = { sleeps += it }
    )

    private fun failing(error: Throwable, vararg before: StreamEvent): Flow<StreamEvent> = flow {
        before.forEach { emit(it) }
        throw error
    }

    private val request = ChatRequest("claude-sonnet-5-5", null, listOf(LlmMessage.user("Hi")), 1_000)

    @Test
    fun `transient errors before content are retried with backoff`() = runTest {
        val adapter =
            FakeAdapter(
                scripts =
                    listOf(
                        failing(LlmError.Overloaded(d, null), StreamEvent.Started("r0", null)),
                        failing(ConnectException("refused")),
                        flowOf(*okEvents.toTypedArray())
                    )
            )
        val events = gateway(adapter).stream(target(), request, UsagePurpose.CHAT).toList()
        assertThat(events.last()).isInstanceOf(StreamEvent.Completed::class.java)
        assertThat(sleeps).containsExactly(1_000L, 3_000L).inOrder()
        assertThat(adapter.requests).hasSize(3)
    }

    @Test
    fun `retry-after is honoured and capped`() = runTest {
        val adapter =
            FakeAdapter(
                scripts = listOf(failing(LlmError.RateLimited(d, 90_000)), flowOf(*okEvents.toTypedArray()))
            )
        gateway(adapter).stream(target(), request, UsagePurpose.CHAT).toList()
        assertThat(sleeps).containsExactly(20_000L)
    }

    @Test
    fun `gives up after three attempts`() = runTest {
        val adapter = FakeAdapter(scripts = List(3) { failing(LlmError.ServerError(d)) })
        val e = runCatching {
            gateway(adapter).stream(target(), request, UsagePurpose.CHAT).toList()
        }.exceptionOrNull()
        assertThat(e).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(adapter.requests).hasSize(3)
    }

    @Test
    fun `no retry after content, for non-retryable errors, or for connection tests`() = runTest {
        val afterText =
            FakeAdapter(scripts = listOf(failing(LlmError.ServerError(d), StreamEvent.TextDelta("partial"))))
        val emitted = ArrayList<StreamEvent>()
        val e = runCatching {
            gateway(afterText).stream(target(), request, UsagePurpose.CHAT).collect {
                emitted +=
                    it
            }
        }.exceptionOrNull()
        assertThat(e).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(emitted).containsExactly(StreamEvent.TextDelta("partial"))
        assertThat(afterText.requests).hasSize(1)

        val auth = FakeAdapter(scripts = listOf(failing(LlmError.Unauthorized(d))))
        assertThat(
            runCatching {
                gateway(auth).stream(target(), request, UsagePurpose.CHAT).toList()
            }.exceptionOrNull()
        )
            .isInstanceOf(LlmError.Unauthorized::class.java)

        val test = FakeAdapter(scripts = listOf(failing(LlmError.Overloaded(d, null))))
        assertThat(
            runCatching {
                gateway(test).stream(target(), request, UsagePurpose.TEST).toList()
            }.exceptionOrNull()
        )
            .isInstanceOf(LlmError.Overloaded::class.java)
        assertThat(sleeps).isEmpty()
    }

    @Test
    fun `rejected thinking signature is retried once without replayed thinking`() = runTest {
        val sig = LlmError.InvalidRequest(
            ErrorDetails(
                400,
                "invalid_request_error",
                "Invalid signature in thinking block at messages.1.content.0"
            )
        )
        val adapter = FakeAdapter(scripts = listOf(failing(sig), flowOf(*okEvents.toTypedArray())))
        gateway(adapter).stream(target(), request, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.replayThinking }).containsExactly(true, false).inOrder()
        assertThat(sleeps).isEmpty()
    }

    @Test
    fun `thinking bound to a different conversation is retried once without replayed thinking`() = runTest {
        val bound =
            LlmError.InvalidRequest(
                ErrorDetails(
                    400,
                    "invalid_request_error",
                    "messages.3.content.0: The block is bound to a different conversation"
                )
            )
        val adapter = FakeAdapter(scripts = listOf(failing(bound), flowOf(*okEvents.toTypedArray())))
        gateway(adapter).stream(target(), request, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.replayThinking }).containsExactly(true, false).inOrder()
    }

    @Test
    fun `rejected cache marks are resent once without them, and that provider gets none afterwards`() = runTest {
        val refused =
            LlmError.InvalidRequest(
                ErrorDetails(400, "invalid_request_error", "system.0.cache_control: Extra inputs are not permitted")
            )
        val cached = request.copy(cache = PromptCacheSpec(CacheLifetime.ONE_HOUR))
        val ok = { flowOf(*okEvents.toTypedArray()) }
        val adapter = FakeAdapter(scripts = listOf(failing(refused), ok(), ok(), ok()))
        val g = gateway(adapter)
        g.stream(target(), cached, UsagePurpose.CHAT).toList()
        g.stream(target(), cached, UsagePurpose.CHAT).toList()
        val other = target(provider(ApiFormat.ANTHROPIC_MESSAGES).copy(id = "p2"))
        g.stream(other, cached, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.cache != null }).containsExactly(true, false, false, true).inOrder()
        assertThat(sleeps).isEmpty()
    }

    @Test
    fun `no cache resend after content, for other errors, or without marks`() = runTest {
        val refused =
            LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "cache_control: too many blocks"))
        val cached = request.copy(cache = PromptCacheSpec(CacheLifetime.ONE_HOUR))
        val afterContent = FakeAdapter(scripts = listOf(failing(refused, StreamEvent.TextDelta("Hi"))))
        assertThat(
            runCatching { gateway(afterContent).stream(target(), cached, UsagePurpose.CHAT).toList() }
                .exceptionOrNull()
        ).isSameInstanceAs(refused)
        val other = LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "max_tokens: too large"))
        val otherError = FakeAdapter(scripts = listOf(failing(other)))
        assertThat(
            runCatching { gateway(otherError).stream(target(), cached, UsagePurpose.CHAT).toList() }
                .exceptionOrNull()
        ).isSameInstanceAs(other)
        val noMarks = FakeAdapter(scripts = listOf(failing(refused)))
        assertThat(
            runCatching { gateway(noMarks).stream(target(), request, UsagePurpose.CHAT).toList() }
                .exceptionOrNull()
        ).isSameInstanceAs(refused)
        assertThat(afterContent.requests.size + otherError.requests.size + noMarks.requests.size).isEqualTo(3)
    }

    @Test
    fun `refused reasoning summaries are resent once without them, and that provider asks for none afterwards`() =
        runTest {
            val refused =
                LlmError.InvalidRequest(
                    ErrorDetails(
                        400,
                        "invalid_request_error",
                        "Your organization must be verified to generate reasoning summaries. Please go to: ..."
                    )
                )
            val ok = { flowOf(*okEvents.toTypedArray()) }
            val adapter = FakeAdapter(ApiFormat.OPENAI_RESPONSES, listOf(failing(refused), ok(), ok(), ok()))
            val g = gateway(adapter)
            val openAi = target(provider(ApiFormat.OPENAI_RESPONSES))
            g.stream(openAi, request, UsagePurpose.CHAT).toList()
            g.stream(openAi, request, UsagePurpose.CHAT).toList()
            g.stream(target(provider(ApiFormat.OPENAI_RESPONSES).copy(id = "p2")), request, UsagePurpose.CHAT).toList()
            assertThat(adapter.requests.map { it.includeThinking }).containsExactly(true, false, false, true).inOrder()
            assertThat(sleeps).isEmpty()
        }

    @Test
    fun `no summary resend after content or when thinking is already off`() = runTest {
        val refused =
            LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "Reasoning summaries are unavailable."))
        val openAi = target(provider(ApiFormat.OPENAI_RESPONSES))
        val afterContent =
            FakeAdapter(ApiFormat.OPENAI_RESPONSES, listOf(failing(refused, StreamEvent.TextDelta("Hi"))))
        assertThat(
            runCatching { gateway(afterContent).stream(openAi, request, UsagePurpose.CHAT).toList() }.exceptionOrNull()
        ).isSameInstanceAs(refused)
        val off = FakeAdapter(ApiFormat.OPENAI_RESPONSES, listOf(failing(refused)))
        assertThat(
            runCatching {
                gateway(off).stream(openAi, request.copy(includeThinking = false), UsagePurpose.CHAT).toList()
            }.exceptionOrNull()
        ).isSameInstanceAs(refused)
    }

    @Test
    fun `a reasoning item without its follower is resent once without replayed thinking`() = runTest {
        val pairing =
            LlmError.InvalidRequest(
                ErrorDetails(
                    400,
                    "invalid_request_error",
                    "Item 'rs_1' of type 'reasoning' was provided without its required following item."
                )
            )
        val adapter =
            FakeAdapter(ApiFormat.OPENAI_RESPONSES, listOf(failing(pairing), flowOf(*okEvents.toTypedArray())))
        gateway(adapter).stream(target(provider(ApiFormat.OPENAI_RESPONSES)), request, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.replayThinking }).containsExactly(true, false).inOrder()
    }

    @Test
    fun `a refused output limit is resent once with the default one`() = runTest {
        val long = request.copy(maxOutputTokens = 128_000)
        val refusals =
            listOf(
                402 to "This request requires more credits, or fewer max_tokens.",
                429 to "Request too large for gpt-6 on tokens per min (TPM): Limit 30000, Requested 130000.",
                400 to "max_tokens: 128000 > 64000, which is the maximum allowed number of output tokens"
            )
        for ((status, message) in refusals) {
            val refused = ErrorMapper.fromHttp(status, """{"error":{"message":"$message"}}""")
            val adapter = FakeAdapter(scripts = listOf(failing(refused), flowOf(*okEvents.toTypedArray())))
            gateway(adapter).stream(target(), long, UsagePurpose.CHAT).toList()
            assertThat(adapter.requests.map { it.maxOutputTokens }).containsExactly(128_000, 16_000).inOrder()
        }
        assertThat(sleeps).isEmpty()
    }

    @Test
    fun `no resend with a lower limit twice, after content, at the default or for other errors`() = runTest {
        val refused = ErrorMapper.fromHttp(402, """{"error":{"message":"Insufficient credits"}}""")
        val other = ErrorMapper.fromHttp(400, """{"error":{"message":"messages: invalid role"}}""")
        val long = request.copy(maxOutputTokens = 128_000)
        suspend fun limitsSent(chat: ChatRequest, vararg scripts: Flow<StreamEvent>): List<Int> {
            val adapter = FakeAdapter(scripts = scripts.toList())
            assertThat(runCatching { gateway(adapter).stream(target(), chat, UsagePurpose.CHAT).toList() }.isFailure)
                .isTrue()
            return adapter.requests.map { it.maxOutputTokens }
        }
        assertThat(limitsSent(long, failing(refused), failing(refused))).containsExactly(128_000, 16_000).inOrder()
        assertThat(limitsSent(long, failing(refused, StreamEvent.TextDelta("Hi")))).containsExactly(128_000)
        assertThat(limitsSent(request.copy(maxOutputTokens = 16_000), failing(refused))).containsExactly(16_000)
        assertThat(limitsSent(long, failing(other))).containsExactly(128_000)
    }

    private val gemini = target(provider(ApiFormat.GEMINI_INTERACTIONS, auth = AuthScheme.X_GOOG_API_KEY))

    /** A second question to Gemini whose history holds a thought stored under [format]. */
    private fun geminiRequest(format: ApiFormat = ApiFormat.GEMINI_INTERACTIONS, maxOutput: Int = 16_000): ChatRequest {
        val thought = LlmPart.Thinking("", "sig", ProviderReplay(format, "gemini-helium", """{"type":"thought"}"""))
        val reply = LlmMessage(LlmRole.ASSISTANT, listOf(thought, LlmPart.Text("Hello")))
        return ChatRequest(
            "gemini-helium",
            null,
            listOf(LlmMessage.user("Hi"), reply, LlmMessage.user("And?")),
            maxOutput
        )
    }

    private val geminiRefusal = LlmError.InvalidRequest(ErrorDetails(400, "invalid_request", "Step 3 is not valid."))

    private val before = TurnSettings(ReasoningEffort.MEDIUM, "Cupcake")
    private val changed =
        request.copy(
            system = "You are Cupcake.",
            messages = listOf(LlmMessage.user("Hi").copy(settings = before.copy(level = ReasoningEffort.MAX))),
            start = ChatStart(before, "You are Cupcake.", ReasoningEffort.MAX)
        )
    private val noChanges =
        LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "messages.1: Unexpected role"))

    @Test
    fun `refused changes are sent once more at the top, and that model of that provider gets none afterwards`() =
        runTest {
            val ok = { flowOf(*okEvents.toTypedArray()) }
            val adapter = FakeAdapter(scripts = listOf(failing(noChanges), ok(), ok(), ok(), ok()))
            val g = gateway(adapter)
            g.stream(target(), changed, UsagePurpose.CHAT).toList()
            g.stream(target(), changed, UsagePurpose.CHAT).toList()
            g.stream(target(provider().copy(id = "p2")), changed, UsagePurpose.CHAT).toList()
            g.stream(target(), changed.copy(modelId = "claude-opus-5-5"), UsagePurpose.CHAT).toList()
            assertThat(adapter.requests.map { it.start != null })
                .containsExactly(true, false, false, true, true).inOrder()
            assertThat(adapter.requests[1]).isEqualTo(changed.begunAnew())
            assertThat(adapter.requests[1].reasoningEffort).isEqualTo(ReasoningEffort.MAX)
            assertThat(sleeps).isEmpty()
        }

    @Test
    fun `a 400 for another reason than the changes remembers nothing`() = runTest {
        val ok = flowOf(*okEvents.toTypedArray())
        val adapter = FakeAdapter(scripts = listOf(failing(noChanges), failing(noChanges), ok))
        val g = gateway(adapter)
        val error = runCatching { g.stream(target(), changed, UsagePurpose.CHAT).toList() }.exceptionOrNull()
        assertThat(error).isSameInstanceAs(noChanges)
        g.stream(target(), changed, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.start != null }).containsExactly(true, false, true).inOrder()
    }

    @Test
    fun `refusals with a known reason come first and keep the changes, without cache marks there are none`() = runTest {
        val limit =
            LlmError.InvalidRequest(ErrorDetails(400, "invalid_request_error", "max_tokens: 100000 > 64000, which is"))
        val marks =
            LlmError.InvalidRequest(
                ErrorDetails(400, "invalid_request_error", "system.0.cache_control: Extra inputs are not permitted")
            )
        val ok = { flowOf(*okEvents.toTypedArray()) }
        val adapter = FakeAdapter(scripts = listOf(failing(limit), ok(), failing(marks), ok(), ok()))
        val g = gateway(adapter)
        g.stream(target(), changed.copy(maxOutputTokens = 100_000), UsagePurpose.CHAT).toList()
        val cached = changed.copy(cache = PromptCacheSpec(CacheLifetime.ONE_HOUR))
        g.stream(target(), cached, UsagePurpose.CHAT).toList()
        g.stream(target(), cached, UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.start != null })
            .containsExactly(true, true, true, false, false).inOrder()
    }

    @Test
    fun `no second try for changes after content or in a test`() = runTest {
        val late = FakeAdapter(scripts = listOf(failing(noChanges, StreamEvent.TextDelta("Hi"))))
        assertThat(
            runCatching { gateway(late).stream(target(), changed, UsagePurpose.CHAT).toList() }.exceptionOrNull()
        ).isSameInstanceAs(noChanges)
        val test = FakeAdapter(scripts = listOf(failing(noChanges)))
        assertThat(
            runCatching { gateway(test).stream(target(), changed, UsagePurpose.TEST).toList() }.exceptionOrNull()
        ).isSameInstanceAs(noChanges)
        assertThat(late.requests.size + test.requests.size).isEqualTo(2)
    }

    @Test
    fun `a Gemini request with thoughts that gets a 400 is resent once as flat text`() = runTest {
        val adapter =
            FakeAdapter(
                ApiFormat.GEMINI_INTERACTIONS,
                listOf(failing(geminiRefusal), flowOf(*okEvents.toTypedArray()))
            )
        val events = gateway(adapter).stream(gemini, geminiRequest(), UsagePurpose.CHAT).toList()
        assertThat(events.last()).isInstanceOf(StreamEvent.Completed::class.java)
        assertThat(adapter.requests.map { it.replayThinking }).containsExactly(true, false).inOrder()
        assertThat(sleeps).isEmpty()
    }

    @Test
    fun `no flat resend twice, after content, without Gemini's thoughts, for other errors or in a test`() = runTest {
        suspend fun sent(
            chat: ChatRequest,
            vararg scripts: Flow<StreamEvent>,
            purpose: UsagePurpose = UsagePurpose.CHAT
        ): Int {
            val adapter = FakeAdapter(ApiFormat.GEMINI_INTERACTIONS, scripts.toList())
            assertThat(runCatching { gateway(adapter).stream(gemini, chat, purpose).toList() }.isFailure).isTrue()
            return adapter.requests.size
        }
        assertThat(sent(geminiRequest(), failing(geminiRefusal), failing(geminiRefusal))).isEqualTo(2)
        assertThat(sent(geminiRequest(), failing(geminiRefusal, StreamEvent.TextDelta("Hi")))).isEqualTo(1)
        assertThat(sent(geminiRequest(ApiFormat.OPENAI_CHAT), failing(geminiRefusal))).isEqualTo(1)
        assertThat(sent(geminiRequest(), failing(LlmError.ContextTooLong(d)))).isEqualTo(1)
        assertThat(sent(geminiRequest(), failing(geminiRefusal), purpose = UsagePurpose.TEST)).isEqualTo(1)
    }

    @Test
    fun `other formats get no flat resend for a 400 they do not explain`() = runTest {
        val adapter = FakeAdapter(ApiFormat.OPENAI_RESPONSES, listOf(failing(geminiRefusal)))
        val chat = geminiRequest(ApiFormat.OPENAI_RESPONSES)
        val openAi = target(provider(ApiFormat.OPENAI_RESPONSES))
        assertThat(
            runCatching { gateway(adapter).stream(openAi, chat, UsagePurpose.CHAT).toList() }.exceptionOrNull()
        ).isSameInstanceAs(geminiRefusal)
    }

    @Test
    fun `a refused output limit keeps Gemini's thoughts`() = runTest {
        val refused = ErrorMapper.fromHttp(400, """{"error":{"message":"max_output_tokens is out of range"}}""")
        val adapter =
            FakeAdapter(ApiFormat.GEMINI_INTERACTIONS, listOf(failing(refused), flowOf(*okEvents.toTypedArray())))
        gateway(adapter).stream(gemini, geminiRequest(maxOutput = 65_536), UsagePurpose.CHAT).toList()
        assertThat(adapter.requests.map { it.maxOutputTokens to it.replayThinking })
            .containsExactly(65_536 to true, 16_000 to true).inOrder()
    }

    @Test
    fun `url policy and lan access are enforced before calling the adapter`() = runTest {
        val adapter = FakeAdapter(scripts = listOf(flowOf(*okEvents.toTypedArray())))
        val insecure = target(provider(ApiFormat.ANTHROPIC_MESSAGES, baseUrl = "http://api.example.com"))
        val e1 = runCatching {
            gateway(adapter).stream(insecure, request, UsagePurpose.CHAT).toList()
        }.exceptionOrNull()
        assertThat((e1 as LlmError.BlockedUrl).reason).isEqualTo(UrlProblem.INSECURE_HTTP)

        val lan = target(provider(ApiFormat.ANTHROPIC_MESSAGES, baseUrl = "http://192.168.1.2:11434"))
        val e2 = runCatching {
            gateway(adapter, lanBlocked = true).stream(lan, request, UsagePurpose.CHAT).toList()
        }.exceptionOrNull()
        assertThat((e2 as LlmError.Network).kind).isEqualTo(NetKind.LAN_BLOCKED)

        val loopback = target(provider(ApiFormat.ANTHROPIC_MESSAGES, baseUrl = "http://127.0.0.1:8787"))
        assertThat(
            gateway(adapter, lanBlocked = true).stream(loopback, request, UsagePurpose.CHAT).toList()
        ).isNotEmpty()
    }

    @Test
    fun `usage is recorded for background purposes only, with cost`() = runTest {
        val adapter = FakeAdapter(scripts = List(3) { flowOf(*okEvents.toTypedArray()) })
        val gw = gateway(adapter)
        // Replies in chats, also those of scheduled tasks, are recorded by the coordinator.
        gw.stream(target(), request, UsagePurpose.CHAT).toList()
        gw.stream(target(), request, UsagePurpose.TASK).toList()
        assertThat(usageRepo.events).isEmpty()
        gw.stream(target(), request, UsagePurpose.TITLE).toList()
        val event = usageRepo.events.single()
        assertThat(event.purpose).isEqualTo(UsagePurpose.TITLE)
        assertThat(event.modelIdSnapshot).isEqualTo("claude-sonnet-5-5")
        // 1000 in at $2/MTok + 500 out at $10/MTok
        assertThat(event.costUsd).isWithin(1e-12).of(0.007)
    }

    @Test
    fun `embeddings are asked for once and recorded with their price`() = runTest {
        val adapter = FakeAdapter()
        val gw = gateway(adapter)
        val question = EmbeddingRequest("text-embedding-3-small", listOf("Hi"), question = true)
        suspend fun embed(tokens: Int?, price: Double?): UsageEvent {
            adapter.embedding = { EmbeddingResult(listOf(floatArrayOf(1f)), tokens) }
            gw.embed(target().provider, question, price)
            return usageRepo.events.last()
        }
        val known = embed(1_000, 0.02)
        assertThat(known.purpose to known.modelIdSnapshot).isEqualTo(UsagePurpose.EMBEDDING to "text-embedding-3-small")
        assertThat(known.costUsd).isWithin(1e-12).of(0.00002)
        assertThat(embed(1_000, null).costUsd).isNull()
        assertThat(embed(null, 0.02).costUsd).isNull()

        var asked = 0
        adapter.embedding = {
            asked++
            throw LlmError.ServerError(ErrorDetails(503))
        }
        val e = runCatching { gw.embed(target().provider, question, null) }.exceptionOrNull()
        assertThat(e).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(asked to sleeps.size).isEqualTo(1 to 0)
        assertThat(usageRepo.events).hasSize(3)
    }

    @Test
    fun `a background call whose provider reports no usage is recorded without a cost`() = runTest {
        val silent = flowOf(StreamEvent.TextDelta("A title"), StreamEvent.Completed(StopReason.END_TURN, null))
        val gw = gateway(FakeAdapter(scripts = listOf(silent, flow { throw LlmError.NotFound(ErrorDetails(404)) })))
        assertThat(gw.complete(target(), request, UsagePurpose.TITLE).text).isEqualTo("A title")
        val event = usageRepo.events.single()
        assertThat(event.usage to event.costUsd).isEqualTo(TokenUsage() to null)
        // A refused one leaves no trace.
        assertThat(runCatching { gw.complete(target(), request, UsagePurpose.TITLE) }.isFailure).isTrue()
        assertThat(usageRepo.events).hasSize(1)
    }

    @Test
    fun `complete aggregates text, thinking, tool calls, usage and timing`() = runTest {
        val timed =
            flow {
                now = 100
                emit(okEvents[0])
                now = 350
                okEvents.drop(1).forEach { emit(it) }
                now = 900
            }
        val result = gateway(FakeAdapter(scripts = listOf(timed))).complete(target(), request, UsagePurpose.MEMORY)
        assertThat(result.text).isEqualTo("Hi there")
        assertThat(result.thinking).isEqualTo("hm")
        assertThat(result.toolCalls.single().name).isEqualTo("noop")
        assertThat(result.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(result.usage).isEqualTo(usage)
        assertThat(result.costUsd).isWithin(1e-12).of(0.007)
        assertThat(result.ttftMs).isEqualTo(350)
        assertThat(result.durationMs).isEqualTo(900)
        assertThat(result.responseModel).isEqualTo("claude-sonnet-5-5")
    }

    @Test
    fun `unsupported api formats fail clearly`() = runTest {
        val t =
            target(provider(ApiFormat.GEMINI_INTERACTIONS, baseUrl = "https://generativelanguage.googleapis.com"))
        val e = runCatching {
            gateway(FakeAdapter()).stream(t, request, UsagePurpose.CHAT).toList()
        }.exceptionOrNull()
        assertThat(e).isInstanceOf(LlmError.InvalidRequest::class.java)
    }

    @Test
    fun `connection test statuses`() = runTest {
        val p = ResolvedProvider(provider(), FAKE_KEY)
        val listed = gateway(
            FakeAdapter(models = {
                List(3) { RemoteModel("m$it", null, null, null, null, null) }
            })
        ).testConnection(p, null)
        assertThat(listed.status).isEqualTo(ConnectionStatus.OK)
        assertThat(listed.modelsFound).isEqualTo(3)

        val badKey = gateway(
            FakeAdapter(models = {
                throw LlmError.Unauthorized(ErrorDetails(401))
            })
        ).testConnection(p, null)
        assertThat(badKey.status).isEqualTo(ConnectionStatus.AUTH_FAILED)

        val noKey = gateway(FakeAdapter()).testConnection(ResolvedProvider(provider(), null), null)
        assertThat(noKey.status).isEqualTo(ConnectionStatus.AUTH_FAILED)

        val down = gateway(FakeAdapter(models = { throw ConnectException("refused") })).testConnection(p, null)
        assertThat(down.status).isEqualTo(ConnectionStatus.UNREACHABLE)

        val insecure = gateway(
            FakeAdapter()
        ).testConnection(ResolvedProvider(provider(baseUrl = "http://example.com"), FAKE_KEY), null)
        assertThat(insecure.status).isEqualTo(ConnectionStatus.INSECURE_URL)

        val lan =
            ResolvedProvider(
                provider(ApiFormat.OPENAI_CHAT, baseUrl = "http://10.0.0.5:1234/v1", auth = AuthScheme.NONE),
                null
            )
        val blocked = gateway(FakeAdapter(ApiFormat.OPENAI_CHAT), lanBlocked = true).testConnection(lan, null)
        assertThat(blocked.status).isEqualTo(ConnectionStatus.LAN_PERMISSION_NEEDED)
    }

    @Test
    fun `without a model to ask, only the model list is read, and a missing one is no error`() = runTest {
        val p = ResolvedProvider(provider(), FAKE_KEY)
        val adapter = FakeAdapter(models = { listOf(RemoteModel("m", null, null, null, null, null)) })
        assertThat(gateway(adapter).testConnection(p, null).status).isEqualTo(ConnectionStatus.OK)

        val without = FakeAdapter(models = { throw LlmError.NotFound(ErrorDetails(404, providerMessage = "no route")) })
        val r = gateway(without).testConnection(p, null)
        assertThat(r.status).isEqualTo(ConnectionStatus.NO_MODEL_LIST)
        assertThat(r.message).isEqualTo("404 no route")
        assertThat(r.latencyMs to r.modelsFound).isEqualTo(null to null)

        assertThat(adapter.requests + without.requests).isEmpty()
        assertThat(usageRepo.events).isEmpty()
    }

    @Test
    fun `a cancelled test has no result`() = runTest {
        var result: ConnectionTestResult? = null
        val test =
            launch {
                result = gateway(FakeAdapter(models = { awaitCancellation() }))
                    .testConnection(ResolvedProvider(provider(), FAKE_KEY), null)
            }
        testScheduler.runCurrent()
        assertThat(test.isActive).isTrue()
        test.cancelAndJoin()
        assertThat(result).isNull()
    }

    @Test
    fun `connection test with a probe prompt reports time to first token, even without a models endpoint`() = runTest {
        val probe =
            flow {
                now += 40
                emit(StreamEvent.TextDelta("OK"))
                emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(10, 2)))
            }
        val adapter = FakeAdapter(scripts = listOf(probe), models = { throw LlmError.NotFound(ErrorDetails(404)) })
        val r = gateway(adapter).testConnection(ResolvedProvider(provider(), FAKE_KEY), "claude-haiku-5-5")
        assertThat(r.status).isEqualTo(ConnectionStatus.OK)
        assertThat(r.ttftMs).isEqualTo(40)
        assertThat(r.probeModel).isEqualTo("claude-haiku-5-5")
        assertThat(adapter.requests.single().maxOutputTokens).isEqualTo(LlmGatewayImpl.PROBE_MAX_TOKENS)
        assertThat(usageRepo.events.single().purpose).isEqualTo(UsagePurpose.TEST)
    }
}
