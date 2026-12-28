package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import kotlinx.serialization.Serializable

/** Why a model call was made; background calls are recorded so their spend is visible. TASK: a scheduled task's reply. */
enum class UsagePurpose {
    CHAT,
    TITLE,
    MEMORY,
    TEST,
    SUMMARY,
    TASK,

    /** The sentences about the day on Home. */
    BRIEF,

    /** Memories that become one (`MemoryTidier`). */
    TIDY,

    /** Texts turned into numbers, to find memories by meaning (`MemoryVectors`). */
    EMBEDDING,

    /** The Life map (`LifeMapWriter`). */
    LIFE_MAP;

    /** A reply in a chat. `GenerationCoordinator` records these itself, step by step and with the chat's id. */
    val isReply: Boolean get() = this == CHAT || this == TASK
}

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
