package io.github.mirageyep.personalagent.data.llm

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.CompletedToolCall
import io.github.mirageyep.personalagent.domain.llm.CompletionResult
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.HostKind
import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSupport
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.RetryPolicy
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.UrlCheck
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.llm.UrlProblem
import io.github.mirageyep.personalagent.domain.llm.begunAnew
import io.github.mirageyep.personalagent.domain.llm.isContent
import io.github.mirageyep.personalagent.domain.llm.sendsThoughts
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow

/**
 * Selects the adapter by API format, enforces [UrlPolicy] and LAN access, retries transient failures before any
 * content arrives (never for connection tests), recovers once from rejected thinking signatures by resending
 * without replayed thinking, once from rejected prompt cache marks by resending without them, and once from refused
 * reasoning summaries by resending without thinking text (that provider then gets no marks or no summaries until the
 * app restarts). A refused output limit is resent once with the default one, and a request that changes the level or persona
 * further down once with both at the top. Records usage for non-chat purposes (chat
 * usage is the coordinator's job).
 */
class LlmGatewayImpl(
    adapters: List<ChatAdapter>,
    private val lanAccess: LanAccess,
    private val usage: UsageRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) : LlmGateway {
    private val adapters = adapters.associateBy { it.format }

    /** Providers that refused prompt cache marks in this process (PLAN §9.4.7). */
    private val cacheRefused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Providers that refused reasoning summaries in this process (PLAN §9.4.20). */
    private val summaryRefused: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Provider and model that refused a new level or persona in the middle of a chat in this process (PLAN §9.6.7). */
    private val changesRefused: MutableSet<Pair<String, String>> = ConcurrentHashMap.newKeySet()

    override fun stream(target: ResolvedTarget, request: ChatRequest, purpose: UsagePurpose): Flow<StreamEvent> = flow {
        val provider = target.provider.provider
        val check = preflight(target.provider)
        val adapter = adapterFor(provider.apiFormat)
        var current = if (provider.id in cacheRefused) request.copy(cache = null) else request
        if (provider.id in summaryRefused) current = current.copy(includeThinking = false)
        val model = provider.id to request.modelId
        // Without cache marks there is nothing that a change in the middle of the chat could keep.
        if (model in changesRefused || provider.id in cacheRefused) current = current.begunAnew()
        var begunAnew = false
        var attempt = 1
        var strippedThinking = false
        while (true) {
            var sawContent = false
            var failure: LlmError? = null
            adapter
                .stream(target, current)
                .catch { failure = ErrorMapper.fromThrowable(it, check.hostKind != HostKind.PUBLIC) }
                .collect { event ->
                    if (event.isContent) {
                        sawContent = true
                        // Only now it is clear that the changes were the reason.
                        if (begunAnew) changesRefused += model
                    }
                    if (event is StreamEvent.Completed && !purpose.isReply) record(target, purpose, event.usage)
                    emit(event)
                }
            val error = failure ?: return@flow
            if (sawContent || purpose == UsagePurpose.TEST) throw error
            if (!strippedThinking && error is LlmError.InvalidRequest && error.isThinkingSignatureProblem) {
                strippedThinking = true
                current = current.copy(replayThinking = false)
                continue
            }
            if (current.includeThinking && error is LlmError.InvalidRequest && error.isReasoningSummaryProblem) {
                summaryRefused += provider.id
                current = current.copy(includeThinking = false)
                continue
            }
            if (current.cache != null && error is LlmError.InvalidRequest && error.isPromptCacheProblem) {
                cacheRefused += provider.id
                current = current.copy(cache = null).begunAnew()
                continue
            }
            if (current.maxOutputTokens > ContextWindowPlanner.DEFAULT_MAX_OUTPUT && error.mayAcceptLessOutput) {
                current = current.copy(maxOutputTokens = ContextWindowPlanner.DEFAULT_MAX_OUTPUT)
                continue
            }
            // Nobody documents all the words for a refused change, so any other 400 gets one try begun anew (PLAN §9.6.7).
            if (current.start != null && error is LlmError.InvalidRequest) {
                begunAnew = true
                current = current.begunAnew()
                continue
            }
            // Google does not document how it words a refused thought, so any 400 gets one try as flat text. This comes
            // last: a refusal with a known reason keeps the thoughts (PLAN §9.4.21).
            if (!strippedThinking && error is LlmError.InvalidRequest &&
                provider.apiFormat == ApiFormat.GEMINI_INTERACTIONS && current.sendsThoughts(provider.apiFormat)
            ) {
                strippedThinking = true
                current = current.copy(replayThinking = false)
                continue
            }
            val wait = RetryPolicy.delayBeforeRetry(error, attempt) ?: throw error
            sleep(wait)
            attempt++
        }
    }

    override suspend fun complete(
        target: ResolvedTarget,
        request: ChatRequest,
        purpose: UsagePurpose
    ): CompletionResult {
        val started = clock.now()
        var firstContentAt: Long? = null
        val text = StringBuilder()
        val thinking = StringBuilder()
        val calls = ArrayList<CompletedToolCall>()
        var stop = StopReason.UNKNOWN
        var usage: TokenUsage? = null
        var model: String? = null
        stream(target, request, purpose).collect { e ->
            if (e.isContent && firstContentAt == null) firstContentAt = clock.now()
            when (e) {
                is StreamEvent.Started -> model = e.model ?: model

                is StreamEvent.TextDelta -> text.append(e.text)

                is StreamEvent.ThinkingDelta -> thinking.append(e.text)

                is StreamEvent.ToolCallComplete -> calls += CompletedToolCall(e.id, e.name, e.argumentsJson)

                is StreamEvent.UsageUpdate -> usage = e.usage

                is StreamEvent.Completed -> {
                    stop = e.stopReason
                    usage = e.usage ?: usage
                }

                else -> Unit
            }
        }
        val end = clock.now()
        return CompletionResult(
            text = text.toString(),
            thinking = thinking.toString(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
            costUsd = CostCalculator.cost(
                usage,
                target.model.pricing,
                rule = PromptCacheSupport.priceRule(target.provider.provider)
            ),
            ttftMs = firstContentAt?.let { it - started },
            durationMs = end - started,
            responseModel = model
        )
    }

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> {
        val check = preflight(provider)
        return try {
            adapterFor(provider.provider.apiFormat).listModels(provider)
        } catch (t: Throwable) {
            throw ErrorMapper.fromThrowable(t, check.hostKind != HostKind.PUBLIC)
        }
    }

    override suspend fun embed(
        provider: ResolvedProvider,
        request: EmbeddingRequest,
        inputPerMTok: Double?
    ): EmbeddingResult {
        val check = preflight(provider)
        val result =
            try {
                adapterFor(provider.provider.apiFormat).embed(provider, request)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                throw ErrorMapper.fromThrowable(t, check.hostKind != HostKind.PUBLIC)
            }
        record(
            provider,
            request.modelId,
            ModelPricing(inputPerMTok = inputPerMTok, outputPerMTok = inputPerMTok?.let { 0.0 }),
            UsagePurpose.EMBEDDING,
            result.inputTokens?.let { TokenUsage(inputTokens = it, outputTokens = 0) }
        )
        return result
    }

    override suspend fun testConnection(provider: ResolvedProvider, probeModelId: String?): ConnectionTestResult {
        val started = clock.now()
        fun result(
            status: ConnectionStatus,
            message: String,
            latency: Long? = null,
            models: Int? = null,
            ttft: Long? = null
        ) = ConnectionTestResult(status, latency, models, probeModelId, ttft, message, clock.now())

        try {
            preflight(provider)
        } catch (e: LlmError) {
            return result(statusFor(e), describe(e))
        }
        var latency: Long? = null
        var modelsFound: Int? = null
        try {
            modelsFound = listModels(provider).size
            latency = clock.now() - started
        } catch (e: LlmError) {
            // Some servers have no /models; a probe prompt can still prove the connection works.
            if (e !is LlmError.NotFound) return result(statusFor(e), describe(e))
            if (probeModelId == null) return result(ConnectionStatus.NO_MODEL_LIST, describe(e))
        }
        if (probeModelId == null) return result(ConnectionStatus.OK, "Listed $modelsFound models", latency, modelsFound)

        val probe = probeTarget(provider, probeModelId)
        return try {
            val r =
                complete(
                    probe,
                    ChatRequest(
                        modelId = probeModelId,
                        system = null,
                        messages = listOf(LlmMessage.user("Reply with the single word: OK")),
                        maxOutputTokens = PROBE_MAX_TOKENS,
                        reasoningEffort =
                            probe.model.capabilities.reasoningEfforts.filter { it != ReasoningEffort.NONE }.minOrNull(),
                        includeThinking = false
                    ),
                    UsagePurpose.TEST
                )
            result(
                ConnectionStatus.OK,
                "Model replied (${r.stopReason.name.lowercase()})",
                latency ?: r.durationMs,
                modelsFound,
                r.ttftMs
            )
        } catch (e: LlmError) {
            result(statusFor(e), describe(e), latency, modelsFound)
        }
    }

    private fun preflight(provider: ResolvedProvider): UrlCheck.Ok {
        val p = provider.provider
        if (p.authScheme != AuthScheme.NONE && provider.apiKey.isNullOrBlank()) throw LlmError.MissingApiKey()
        val check = UrlPolicy.check(p.baseUrl, p.options.allowInsecureHttp)
        if (check is UrlCheck.Rejected) throw LlmError.BlockedUrl(check.problem)
        check as UrlCheck.Ok
        if (check.hostKind == HostKind.PRIVATE &&
            lanAccess.isBlocked(check.host)
        ) {
            throw LlmError.Network(NetKind.LAN_BLOCKED)
        }
        return check
    }

    private fun adapterFor(format: ApiFormat): ChatAdapter = adapters[format] ?: throw LlmError.InvalidRequest(
        io.github.mirageyep.personalagent.domain.llm
            .ErrorDetails(providerMessage = "API format $format is not supported yet")
    )

    /** A provider that reports no [reported] usage still made a call, so that is recorded too (PLAN §9.4.22). */
    private suspend fun record(target: ResolvedTarget, purpose: UsagePurpose, reported: TokenUsage?) =
        record(target.provider, target.model.modelId, target.model.pricing, purpose, reported)

    private suspend fun record(
        provider: ResolvedProvider,
        modelId: String,
        pricing: ModelPricing?,
        purpose: UsagePurpose,
        reported: TokenUsage?
    ) {
        val tokens = reported ?: TokenUsage()
        usage.record(
            UsageEvent(
                id = ids.newId(),
                at = clock.now(),
                purpose = purpose,
                providerId = provider.provider.id,
                modelIdSnapshot = modelId,
                conversationId = null,
                usage = tokens,
                costUsd =
                    CostCalculator.cost(
                        tokens,
                        pricing,
                        rule = PromptCacheSupport.priceRule(provider.provider)
                    )
            )
        )
    }

    /** The probe may target a model that is not saved yet; assume the most conservative capabilities. */
    private suspend fun probeTarget(provider: ResolvedProvider, modelId: String): ResolvedTarget {
        val now = clock.now()
        val model =
            ModelConfig(
                id = "probe",
                providerId = provider.provider.id,
                modelId = modelId,
                displayName = modelId,
                capabilities = ModelCapabilities(temperature = false),
                contextWindow = null,
                maxOutputTokens = null,
                pricing = null,
                defaults = GenerationDefaults(),
                favorite = false,
                enabled = true,
                source = ModelSource.MANUAL,
                sortOrder = 0,
                createdAt = now,
                updatedAt = now
            )
        return ResolvedTarget(provider, model)
    }

    companion object {
        /** Large enough for models that think before answering. */
        const val PROBE_MAX_TOKENS = 64

        fun statusFor(e: LlmError): ConnectionStatus = when (e) {
            is LlmError.Unauthorized, is LlmError.MissingApiKey -> ConnectionStatus.AUTH_FAILED

            is LlmError.BlockedUrl ->
                if (e.reason == UrlProblem.INSECURE_HTTP) ConnectionStatus.INSECURE_URL else ConnectionStatus.ERROR

            is LlmError.Network ->
                if (e.kind ==
                    NetKind.LAN_BLOCKED
                ) {
                    ConnectionStatus.LAN_PERMISSION_NEEDED
                } else {
                    ConnectionStatus.UNREACHABLE
                }

            is LlmError.Timeout, is LlmError.Tls -> ConnectionStatus.UNREACHABLE

            else -> ConnectionStatus.ERROR
        }

        fun describe(e: LlmError): String =
            listOfNotNull(e.details.httpStatus?.toString(), e.details.providerMessage ?: e.code)
                .joinToString(" ")
                .take(300)
    }
}
