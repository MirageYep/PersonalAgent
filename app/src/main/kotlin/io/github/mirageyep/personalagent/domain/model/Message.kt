package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import kotlinx.serialization.Serializable

enum class MessageRole { USER, ASSISTANT, TOOL }

enum class MessageStatus { PENDING, STREAMING, COMPLETE, CANCELLED, ERROR, INTERRUPTED }

@Serializable
data class Message(
    val id: String,
    val conversationId: String,
    /** Previous message in the branch; siblings (same parent) are alternative variants. */
    val parentId: String?,
    /** Per-conversation insertion order. */
    val seq: Int,
    val role: MessageRole,
    val status: MessageStatus,
    val providerId: String? = null,
    val modelRef: String? = null,
    val modelIdSnapshot: String? = null,
    val providerNameSnapshot: String? = null,
    val personaIdSnapshot: String? = null,
    val createdAt: Long,
    val completedAt: Long? = null,
    val ttftMs: Long? = null,
    val durationMs: Long? = null,
    val usage: TokenUsage? = null,
    val costUsd: Double? = null,
    val stopReason: StopReason? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val memoryIdsUsed: List<String> = emptyList(),
    val parts: List<MessagePart> = emptyList(),
    /** The scheduled task that sent this message, not the user. The task may be gone. */
    val taskId: String? = null
)

/**
 * [FILE] is a text file attached to a user message: its contents in `text`, its name in `fileName`.
 * [SERVER_TOOL_CALL] and [SERVER_TOOL_RESULT] are a provider's own tool (Anthropic web search, PLAN §9.3.9): the raw
 * blocks are kept in the replay fields, a readable version in `text`.
 */
enum class PartType { TEXT, THINKING, IMAGE, TOOL_CALL, TOOL_RESULT, FILE, SERVER_TOOL_CALL, SERVER_TOOL_RESULT }

@Serializable
data class MessagePart(
    val id: String,
    val messageId: String,
    val idx: Int,
    val type: PartType,
    val text: String? = null,
    val mimeType: String? = null,
    val localPath: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolArgsJson: String? = null,
    val toolResultJson: String? = null,
    val isError: Boolean = false,
    val signature: String? = null,
    /** Opaque provider data that must be resent verbatim to the same API format and model. */
    val replayFormat: ApiFormat? = null,
    val replayModelId: String? = null,
    val replayJson: String? = null,
    /** For [PartType.TOOL_RESULT]: what became of the call. */
    val toolStatus: ToolRunStatus? = null,
    /** For [PartType.FILE]: the name the file had on the device. */
    val fileName: String? = null,
    /** For a [PartType.TEXT] part with web search citations: a JSON list of `Citation`. */
    val citationsJson: String? = null
)
