package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.TokenUsage

/** Why a model call was made; background calls are recorded so their spend is visible. */
enum class UsagePurpose { CHAT, TITLE, MEMORY, TEST, SUMMARY }

data class UsageEvent(
    val id: String,
    val at: Long,
    val purpose: UsagePurpose,
    val providerId: String?,
    val modelIdSnapshot: String?,
    val conversationId: String?,
    val usage: TokenUsage,
    val costUsd: Double?
)
