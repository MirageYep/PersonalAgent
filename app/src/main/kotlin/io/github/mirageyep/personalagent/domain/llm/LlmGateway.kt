package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import kotlinx.coroutines.flow.Flow

/**
 * Entry point for every model call (PLAN §4.2). Picks the adapter by API format, applies [UrlPolicy], LAN access
 * and [RetryPolicy], normalizes errors to [LlmError], and records usage for non-chat purposes.
 */
interface LlmGateway {
    /** Cold stream; cancelling the collector cancels the HTTP call. Errors are thrown as [LlmError]. */
    fun stream(target: ResolvedTarget, request: ChatRequest, purpose: UsagePurpose): Flow<StreamEvent>

    suspend fun complete(target: ResolvedTarget, request: ChatRequest, purpose: UsagePurpose): CompletionResult

    suspend fun listModels(provider: ResolvedProvider): List<RemoteModel>

    /** One try, never repeated. Recorded as [UsagePurpose.EMBEDDING] with [inputPerMTok], null for an unknown price. */
    suspend fun embed(provider: ResolvedProvider, request: EmbeddingRequest, inputPerMTok: Double?): EmbeddingResult

    /** Never throws; failures are reported in the result. */
    suspend fun testConnection(provider: ResolvedProvider, probeModelId: String?): ConnectionTestResult
}
