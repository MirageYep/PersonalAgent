package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

enum class MemoryType { FACT, PREFERENCE, PERSON, GOAL, EVENT, INSTRUCTION }

enum class MemoryStatus { ACTIVE, PENDING, ARCHIVED, REJECTED }

enum class MemorySource { EXTRACTED, USER, IMPORTED }

enum class MemoryAction { CREATED, UPDATED, DELETED, APPROVED, REJECTED, RESTORED }

/** One atomic, third-person statement about the user (at most 200 characters). */
@Serializable
data class Memory(
    val id: String,
    val content: String,
    val type: MemoryType,
    /** 1–5. */
    val importance: Int,
    val status: MemoryStatus,
    val pinned: Boolean = false,
    val sensitive: Boolean = false,
    val source: MemorySource,
    val sourceConversationId: String? = null,
    val sourceMessageId: String? = null,
    val supersededById: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long? = null,
    val useCount: Int = 0
) {
    companion object {
        const val MAX_LENGTH = 200
    }
}

/** Audit trail entry; powers Undo and "Why do you know this?". */
data class MemoryEvent(
    val id: String,
    val memoryId: String,
    val action: MemoryAction,
    val oldContent: String?,
    val newContent: String?,
    val conversationId: String?,
    val at: Long,
    /** The run of tidying up that made the change (PLAN §9.5.4). */
    val runId: String? = null
)
