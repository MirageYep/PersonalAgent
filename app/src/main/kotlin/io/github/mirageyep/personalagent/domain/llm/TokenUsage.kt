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
    val reportedCostUsd: Double? = null,
    /** Server-side web searches (Anthropic `usage.server_tool_use.web_search_requests`); billed per search. */
    val webSearchRequests: Int? = null,
    /** The part of [cacheWriteTokens] kept for an hour (Anthropic `cache_creation.ephemeral_1h_input_tokens`). */
    val cacheWrite1hTokens: Int? = null
) {
    /** Field-wise overlay: values present in [newer] win (stream usage is cumulative). */
    fun mergedWith(newer: TokenUsage): TokenUsage = TokenUsage(
        inputTokens = newer.inputTokens ?: inputTokens,
        outputTokens = newer.outputTokens ?: outputTokens,
        cacheReadTokens = newer.cacheReadTokens ?: cacheReadTokens,
        cacheWriteTokens = newer.cacheWriteTokens ?: cacheWriteTokens,
        reasoningTokens = newer.reasoningTokens ?: reasoningTokens,
        reportedCostUsd = newer.reportedCostUsd ?: reportedCostUsd,
        webSearchRequests = newer.webSearchRequests ?: webSearchRequests,
        cacheWrite1hTokens = newer.cacheWrite1hTokens ?: cacheWrite1hTokens
    )
}

/** Field-wise sum of two steps' usage; a count missing on both sides stays missing. */
fun TokenUsage?.plusOrNull(other: TokenUsage?): TokenUsage? {
    if (this == null) return other
    if (other == null) return this
    fun sum(a: Int?, b: Int?) = if (a == null && b == null) null else (a ?: 0) + (b ?: 0)
    return TokenUsage(
        inputTokens = sum(inputTokens, other.inputTokens),
        outputTokens = sum(outputTokens, other.outputTokens),
        cacheReadTokens = sum(cacheReadTokens, other.cacheReadTokens),
        cacheWriteTokens = sum(cacheWriteTokens, other.cacheWriteTokens),
        reasoningTokens = sum(reasoningTokens, other.reasoningTokens),
        reportedCostUsd =
            if (reportedCostUsd == null && other.reportedCostUsd == null) {
                null
            } else {
                (reportedCostUsd ?: 0.0) + (other.reportedCostUsd ?: 0.0)
            },
        webSearchRequests = sum(webSearchRequests, other.webSearchRequests),
        cacheWrite1hTokens = sum(cacheWrite1hTokens, other.cacheWrite1hTokens)
    )
}

/** [PAUSED]: the provider paused a long turn (Anthropic `pause_turn`); sending the reply back resumes it. */
enum class StopReason {
    END_TURN,
    MAX_TOKENS,
    TOOL_USE,
    STOP_SEQUENCE,
    CONTENT_FILTER,
    REFUSAL,
    CANCELLED,
    UNKNOWN,
    PAUSED
}
