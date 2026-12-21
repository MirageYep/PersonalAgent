package io.github.mirageyep.personalagent.feature.chat

import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.ToolDetails
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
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

    /** One or more web searches in a row (PLAN §9.3.12): their queries and the sources they found. */
    data class WebSearch(
        override val key: String,
        val queries: List<String>,
        val sources: List<WebSource>,
        /** A search of a live reply still waits for its results. */
        val running: Boolean,
        val errorCode: String? = null
    ) : ReplyBlock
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
    val since: Long? = null,
    /** Everyday tools: what happened ("saved", "found", "set"…, PLAN §9.3.2). */
    val outcome: String? = null,
    val count: Int? = null,
    /** The note or reminder the call made or changed. */
    val itemId: String? = null,
    val dueAt: Long? = null,
    /** Why a waiting call asks although its policy would let it run. */
    val askReason: AskReason? = null
)

enum class PauseReason { STEP_LIMIT, SETUP }

private val json = Json { ignoreUnknownKeys = true }

/**
 * Blocks for a reply with client or server tool parts or cited text; empty for a plain reply. [activity] is this
 * thread's waiting or running call. Adjacent text parts (the blocks of one cited answer) become one text, with a
 * `[n]` link after each cited part, numbered by first appearance in the reply.
 */
internal fun Message.toolBlocks(activity: ToolActivity?): List<ReplyBlock> {
    val sorted = parts.sortedBy { it.idx }
    if (sorted.none { it.type in BLOCK_TYPES || (it.type == PartType.TEXT && it.citationsJson != null) }) {
        return emptyList()
    }
    val results = sorted.filter { it.type == PartType.TOOL_RESULT }.associateBy { it.toolCallId }
    val searchResults = sorted.filter { it.type == PartType.SERVER_TOOL_RESULT }.associateBy { it.toolCallId }
    // OpenAI's sources come without titles; a citation of the same address names them (PLAN §9.4.20).
    val citedTitles =
        sorted.filter { it.type == PartType.TEXT }.flatMap(::citationsOf).filter { it.title.isNotBlank() }
            .associate { it.url to it.title }
    val live = status == MessageStatus.STREAMING || status == MessageStatus.PENDING
    val blocks = ArrayList<ReplyBlock>()
    val numbers = LinkedHashMap<String, Int>()
    var text: StringBuilder? = null
    var textKey = ""

    fun flushText() {
        text?.takeIf { it.isNotBlank() }?.let { blocks += ReplyBlock.Text(textKey, it.toString()) }
        text = null
    }

    for (part in sorted) {
        when (part.type) {
            PartType.TEXT -> {
                val body = part.text.orEmpty()
                if (text == null) {
                    text = StringBuilder()
                    textKey = part.id
                }
                text!!.append(withCitations(body, citationsOf(part), numbers))
            }

            PartType.THINKING -> {
                flushText()
                part.text?.takeIf { it.isNotBlank() }?.let { blocks += ReplyBlock.Thinking(part.id, it) }
            }

            PartType.TOOL_CALL -> {
                flushText()
                part.toolCallId?.let { id ->
                    blocks += ReplyBlock.Tool(toolUi(part, results[id], activity?.takeIf { it.callId == id }, live))
                }
            }

            PartType.SERVER_TOOL_CALL -> {
                flushText()
                val result =
                    searchResults[part.toolCallId]?.let(::searchResultOf)?.let { r ->
                        r.copy(
                            sources = r.sources.map { s ->
                                if (s.title.isBlank()) s.copy(title = citedTitles[s.url].orEmpty()) else s
                            }
                        )
                    }
                val query = queryOf(part.toolArgsJson)
                val running = result == null && live
                // Searches in a row, with only thoughts between them, share one card.
                val previous = blocks.lastOrNull { it !is ReplyBlock.Thinking } as? ReplyBlock.WebSearch
                if (previous != null && blocks.last().let { it is ReplyBlock.WebSearch || it is ReplyBlock.Thinking }) {
                    val merged =
                        previous.copy(
                            queries = previous.queries + listOfNotNull(query.ifEmpty { null }),
                            sources = (previous.sources + result?.sources.orEmpty()).distinctBy { it.url },
                            running = previous.running || running,
                            errorCode = previous.errorCode ?: result?.errorCode
                        )
                    blocks[blocks.indexOf(previous)] = merged
                } else {
                    blocks +=
                        ReplyBlock.WebSearch(
                            part.id,
                            listOfNotNull(query.ifEmpty { null }),
                            result?.sources.orEmpty(),
                            running,
                            result?.errorCode
                        )
                }
            }

            else -> Unit
        }
    }
    flushText()
    return blocks
}

private val BLOCK_TYPES = setOf(PartType.TOOL_CALL, PartType.SERVER_TOOL_CALL, PartType.SERVER_TOOL_RESULT)

private fun citationsOf(part: MessagePart): List<Citation> = part.citationsJson?.let {
    try {
        json.decodeFromString(ListSerializer(Citation.serializer()), it)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}.orEmpty()

private fun searchResultOf(part: MessagePart): WebSearchResult = part.toolResultJson?.let {
    try {
        json.decodeFromString(WebSearchResult.serializer(), it)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
} ?: WebSearchResult()

private fun queryOf(args: String?): String = try {
    (
        args?.let {
            json.parseToJsonElement(it)
        } as? JsonObject
        )?.let { (it["query"] as? JsonPrimitive)?.content }.orEmpty()
} catch (e: SerializationException) {
    ""
}

/**
 * "[\[1\]](url)" for each distinct source of [citations], before the text's trailing whitespace: a link that reads
 * "[1]" (the brackets are escaped, or Markdown would take them as a link of their own). An address the text already
 * links (OpenAI writes its citations as Markdown links, PLAN §9.4.20) gets no marker.
 */
internal fun withCitations(text: String, citations: List<Citation>, numbers: MutableMap<String, Int>): String {
    val urls =
        citations.map { it.url }.distinct()
            .filter { it.startsWith("https://") || it.startsWith("http://") }
            .filter { "]($it)" !in text }
    if (urls.isEmpty()) return text
    val markers = urls.joinToString("") { url -> " [\\[${numbers.getOrPut(url) { numbers.size + 1 }}\\]]($url)" }
    val body = text.trimEnd()
    return body + markers + text.substring(body.length)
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
        outcome = details?.outcome,
        count = details?.count,
        itemId = details?.itemId,
        dueAt = details?.dueAt,
        askReason = activity?.askReason,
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
