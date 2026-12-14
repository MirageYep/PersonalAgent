package io.github.mirageyep.personalagent.domain.llm

import kotlinx.serialization.Serializable

/**
 * Token counts reported by a provider for one response, normalized across APIs:
 * [inputTokens] is the **total** prompt size including cached tokens (Anthropic's `input_tokens` excludes cache
 * reads/writes, so its adapter adds them back); [reasoningTokens] are already included in [outputTokens].
 */
@Serializable
data class TokenUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cacheReadTokens: Int? = null,
    val cacheWriteTokens: Int? = null,
    val reasoningTokens: Int? = null,
    /** Cost reported by the provider itself (OpenRouter); wins over local pricing when present. */
    val reportedCostUsd: Double? = null
) {
    /** Field-wise overlay: values present in [newer] win (stream usage is cumulative). */
    fun mergedWith(newer: TokenUsage): TokenUsage = TokenUsage(
        inputTokens = newer.inputTokens ?: inputTokens,
        outputTokens = newer.outputTokens ?: outputTokens,
        cacheReadTokens = newer.cacheReadTokens ?: cacheReadTokens,
        cacheWriteTokens = newer.cacheWriteTokens ?: cacheWriteTokens,
        reasoningTokens = newer.reasoningTokens ?: reasoningTokens,
        reportedCostUsd = newer.reportedCostUsd ?: reportedCostUsd
    )
}

enum class StopReason { END_TURN, MAX_TOKENS, TOOL_USE, STOP_SEQUENCE, CONTENT_FILTER, REFUSAL, CANCELLED, UNKNOWN }
