package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import kotlinx.serialization.Serializable

/** Why a model call was made; background calls are recorded so their spend is visible. TASK: a scheduled task's reply. */
enum class UsagePurpose { CHAT, TITLE, MEMORY, TEST, SUMMARY, TASK }

/** One call. Stored in backups as it is, so new fields need a default value. */
@Serializable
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
