package io.github.mirageyep.personalagent.domain.llm

/** Token counts reported by a provider for one response. Reasoning tokens are already included in output. */
data class TokenUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val cacheReadTokens: Int? = null,
    val cacheWriteTokens: Int? = null,
    val reasoningTokens: Int? = null,
    /** Cost reported by the provider itself (OpenRouter); wins over local pricing when present. */
    val reportedCostUsd: Double? = null
)

enum class StopReason { END_TURN, MAX_TOKENS, TOOL_USE, STOP_SEQUENCE, CONTENT_FILTER, REFUSAL, CANCELLED, UNKNOWN }
