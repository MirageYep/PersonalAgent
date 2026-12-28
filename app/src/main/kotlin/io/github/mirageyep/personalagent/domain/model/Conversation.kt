package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

enum class TitleSource { AUTO, USER }

@Serializable
data class Conversation(
    val id: String,
    val title: String?,
    val titleSource: TitleSource,
    val personaId: String?,
    /** Per-thread model override (model ref); null uses persona or global default. */
    val modelOverrideRef: String?,
    val effortOverride: ReasoningEffort?,
    /** Leaf of the active branch; the visible thread is the path from the root to this message. */
    val activeLeafId: String?,
    val pinned: Boolean,
    val archived: Boolean,
    /** Incognito threads are saved locally but never read or write memory. */
    val incognito: Boolean,
    val memoryCursorMessageId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessageAt: Long?,
    val totalInTokens: Long = 0,
    val totalOutTokens: Long = 0,
    val totalCostUsd: Double = 0.0,
    /** Coding tools (Phase 10a) are offered in this thread. */
    val toolsEnabled: Boolean = false,
    /** Project folder inside the workspace root, for example "demo"; null is the root itself. */
    val workspaceDir: String? = null,
    /** Tools the user allowed without asking in this thread. Never restored from a backup. */
    val toolGrants: List<String> = emptyList(),
    /** The scheduled task that started it. The task may be gone. */
    val taskId: String? = null,
    /** What the messages up to [summaryThroughId] say; the model gets it in their place (PLAN §9.5.3). */
    val summary: String? = null,
    val summaryThroughId: String? = null
)
