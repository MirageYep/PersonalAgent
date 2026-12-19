package io.github.mirageyep.personalagent.feature.chat

import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.ToolDetails
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A reply that used tools, in order. Plain replies have no blocks and keep the simple layout. */
sealed interface ReplyBlock {
    val key: String

    data class Text(override val key: String, val text: String) : ReplyBlock

    data class Thinking(override val key: String, val text: String) : ReplyBlock

    data class Tool(val tool: ToolUi) : ReplyBlock {
        override val key: String get() = tool.callId
    }
}

enum class ToolState {
    /** The model is still writing the arguments, or the call waits its turn. */
    PREPARING,
    WAITING,
    RUNNING,
    DONE,

    /** The reply ended before this call ran. */
    NOT_RUN
}

data class ToolUi(
    val callId: String,
    val name: String,
    val kind: ToolKind,
    /** A path, a command or a search pattern, from the arguments. */
    val target: String,
    val state: ToolState,
    val status: ToolRunStatus? = null,
    /** What the model got back. */
    val output: String? = null,
    val exitCode: Int? = null,
    val added: Int? = null,
    val removed: Int? = null,
    /** Set while it waits for approval. */
    val preview: ToolPreview? = null,
    val since: Long? = null
)

enum class PauseReason { STEP_LIMIT, SETUP }

private val json = Json { ignoreUnknownKeys = true }

/** Blocks for a reply with tool parts; empty for a plain reply. [activity] is this thread's waiting or running call. */
internal fun Message.toolBlocks(activity: ToolActivity?): List<ReplyBlock> {
    val sorted = parts.sortedBy { it.idx }
    if (sorted.none { it.type == PartType.TOOL_CALL }) return emptyList()
    val results = sorted.filter { it.type == PartType.TOOL_RESULT }.associateBy { it.toolCallId }
    val live = status == MessageStatus.STREAMING || status == MessageStatus.PENDING
    return sorted.mapNotNull { part ->
        when (part.type) {
            PartType.TEXT -> part.text?.takeIf { it.isNotBlank() }?.let { ReplyBlock.Text(part.id, it) }

            PartType.THINKING -> part.text?.takeIf { it.isNotBlank() }?.let { ReplyBlock.Thinking(part.id, it) }

            PartType.TOOL_CALL -> part.toolCallId?.let { id ->
                ReplyBlock.Tool(toolUi(part, results[id], activity?.takeIf { it.callId == id }, live))
            }

            else -> null
        }
    }
}

private fun toolUi(call: MessagePart, result: MessagePart?, activity: ToolActivity?, live: Boolean): ToolUi {
    val name = call.toolName.orEmpty()
    val details = result?.toolResultJson?.let {
        try {
            json.decodeFromString(ToolDetails.serializer(), it)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
    val state =
        when {
            activity != null ->
                if (activity.state == ToolActivity.State.WAITING) ToolState.WAITING else ToolState.RUNNING

            result == null -> if (live) ToolState.PREPARING else ToolState.NOT_RUN

            result.toolStatus == ToolRunStatus.RUNNING -> if (live) ToolState.RUNNING else ToolState.DONE

            else -> ToolState.DONE
        }
    val status =
        when {
            state != ToolState.DONE -> null
            result?.toolStatus == ToolRunStatus.RUNNING -> ToolRunStatus.UNKNOWN
            else -> result?.toolStatus
        }
    return ToolUi(
        callId = call.toolCallId.orEmpty(),
        name = name,
        kind = ToolCatalog.kind(name) ?: ToolKind.RUN,
        target = target(name, call.toolArgsJson),
        state = state,
        status = status,
        output = result?.text?.takeIf { state == ToolState.DONE && it.isNotEmpty() },
        exitCode = details?.exitCode,
        added = details?.added,
        removed = details?.removed,
        preview = activity?.preview?.takeIf { state == ToolState.WAITING },
        since = activity?.since
    )
}

/** The argument worth showing; arguments that are still streaming may not parse yet. */
private fun target(name: String, args: String?): String {
    val obj =
        try {
            args?.let { json.parseToJsonElement(it) } as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return ""
    fun str(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when (name) {
        CodingTools.RUN_SHELL -> str("command")
        CodingTools.SEARCH_TEXT -> str("pattern")
        CodingTools.LIST_DIR -> str("path")?.ifBlank { null } ?: "."
        EverydayTools.GET_TIME -> str("timezone")
        EverydayTools.WEB_FETCH -> str("url")
        EverydayTools.SEARCH_NOTES -> str("query")
        EverydayTools.SAVE_NOTE -> str("title")?.ifBlank { null } ?: str("text")?.let(EverydayToolExecutor::titleOf)
        EverydayTools.CREATE_REMINDER -> str("text")
        EverydayTools.REMEMBER -> str("content")
        else -> str("path")
    }.orEmpty()
}

/** Why a finished reply stopped after a tool result, if it did. */
internal fun Message.pauseReason(): PauseReason? {
    if (status != MessageStatus.COMPLETE) return null
    val last = parts.maxByOrNull { it.idx } ?: return null
    if (last.type != PartType.TOOL_RESULT && last.type != PartType.TOOL_CALL) return null
    return if (last.toolResultJson?.contains("\"failure\"") == true) PauseReason.SETUP else PauseReason.STEP_LIMIT
}

/** Model calls made for this reply: one more than the number of finished tool steps. */
internal fun Message.stepCount(): Int {
    val sorted = parts.sortedBy { it.idx }
    return 1 + sorted.indices.count { i ->
        sorted[i].type == PartType.TOOL_RESULT &&
            sorted.getOrNull(i + 1)?.type.let { it != null && it != PartType.TOOL_RESULT }
    }
}

/** True when a tool of this reply changed files or ran a command. */
internal fun Message.didChangeThings(): Boolean = parts.any { p ->
    p.type == PartType.TOOL_RESULT && p.toolStatus == ToolRunStatus.OK && CodingTools.kinds[p.toolName] != ToolKind.READ
}

internal fun Message.canContinue(): Boolean = GenerationCoordinator.canContinue(this)
