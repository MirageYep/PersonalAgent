package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.ServerToolText
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.plusOrNull
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolTranscript
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private val DOMAIN_JSON = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Collects stream events into ordered message parts. Written by the stream and the agent loop, read by the
 * UI/database ticker. One reply may take several steps (model calls); usage is kept per step.
 */
internal class ResponseAccumulator(private val messageId: String, private val ids: IdGenerator) {
    private class Part(val id: String, val type: PartType) {
        val text = StringBuilder()
        var signature: String? = null
        var replay: ProviderReplay? = null
        var closed = false
        var callId: String? = null
        var toolName: String? = null
        val args = StringBuilder()
        var finalArgs: String? = null
        var isError = false
        var status: ToolRunStatus? = null
        var resultJson: String? = null
        var citations: String? = null
    }

    private val parts = ArrayList<Part>()

    /** Tool calls of the current step by their stream index. */
    private val callsByIndex = HashMap<Int, Part>()

    /** Server tool calls (web search) of the current step by their stream index. */
    private val serverByIndex = HashMap<Int, Part>()

    /** Increases whenever the visible content changes. */
    @get:Synchronized
    var version = 0
        private set

    private var stepUsage: TokenUsage? = null
    private var earlierUsage: TokenUsage? = null

    /** The provider answered in the current step, so the call counts even if it reports no tokens. */
    private var stepBegan = false

    /** Usage of every step so far. */
    @get:Synchronized
    val usage: TokenUsage? get() = earlierUsage.plusOrNull(stepUsage)

    @get:Synchronized
    var stopReason: StopReason? = null
        private set

    /** When the first answer text arrived; reasoning before it counts as thinking time. */
    @get:Synchronized
    var firstTextAt: Long? = null
        private set

    @Synchronized
    fun add(event: StreamEvent, now: Long) {
        stepBegan = true
        when (event) {
            is StreamEvent.TextDelta -> {
                if (event.text.isEmpty()) return
                if (firstTextAt == null) firstTextAt = now
                open(PartType.TEXT).text.append(event.text)
                version++
            }

            is StreamEvent.ThinkingDelta -> {
                if (event.text.isEmpty()) return
                open(PartType.THINKING).text.append(event.text)
                version++
            }

            is StreamEvent.ThinkingComplete -> open(PartType.THINKING).apply {
                signature = event.signature
                replay = event.replay
                closed = true
            }

            is StreamEvent.ToolCallStart -> {
                callsByIndex[event.index] = newCall(event.id, event.name)
                version++
            }

            is StreamEvent.ToolCallDelta -> {
                (
                    callsByIndex[event.index] ?: newCall("call_${event.index}", "").also {
                        callsByIndex[event.index] = it
                    }
                    )
                    .args.append(event.argumentsDelta)
                version++
            }

            is StreamEvent.ToolCallComplete -> {
                val part =
                    callsByIndex[event.index] ?: newCall(event.id, event.name).also { callsByIndex[event.index] = it }
                part.callId = event.id
                part.toolName = event.name
                part.finalArgs = event.argumentsJson
                part.replay = event.replay
                version++
            }

            is StreamEvent.ServerToolStart -> {
                serverByIndex[event.index] = newServerCall(event.id, event.name)
                version++
            }

            is StreamEvent.ServerToolCall -> {
                val part =
                    serverByIndex[event.index]
                        ?: newServerCall(event.id, event.name).also { serverByIndex[event.index] = it }
                part.finalArgs = event.inputJson
                part.replay = event.replay
                part.text.setLength(0)
                val url = fieldOf(event.inputJson, "url")
                val query = fieldOf(event.inputJson, "query")
                part.text.append(
                    if (url.isNotEmpty() && query.isEmpty()) ServerToolText.page(url) else ServerToolText.call(query)
                )
                version++
            }

            is StreamEvent.ServerToolResult -> {
                parts +=
                    Part(ids.newId(), PartType.SERVER_TOOL_RESULT).apply {
                        callId = event.toolUseId
                        toolName = event.name
                        text.append(ServerToolText.result(event.result))
                        resultJson = DOMAIN_JSON.encodeToString(WebSearchResult.serializer(), event.result)
                        isError = event.result.errorCode != null
                        status = if (isError) ToolRunStatus.ERROR else ToolRunStatus.OK
                        replay = event.replay
                        closed = true
                    }
                version++
            }

            // Each text block of a search answer is its own part, with its citations (PLAN §9.3.9).
            is StreamEvent.TextBlockEnd -> parts.lastOrNull()?.takeIf { it.type == PartType.TEXT && !it.closed }?.let {
                it.replay = event.replay
                it.citations =
                    event.citations.takeIf { c -> c.isNotEmpty() }
                        ?.let { c -> DOMAIN_JSON.encodeToString(ListSerializer(Citation.serializer()), c) }
                it.closed = true
                version++
            }

            is StreamEvent.UsageUpdate -> stepUsage = stepUsage?.mergedWith(event.usage) ?: event.usage

            is StreamEvent.Completed -> {
                stopReason = event.stopReason
                event.usage?.let { stepUsage = stepUsage?.mergedWith(it) ?: it }
            }

            is StreamEvent.Started -> Unit
        }
    }

    /**
     * Ends the current step: returns its usage and adds it to [usage]. A step that began and reported nothing gives an
     * empty usage and leaves [usage] as it was; one the provider never answered gives null.
     */
    @Synchronized
    fun finishStep(): TokenUsage? {
        val step = stepUsage ?: TokenUsage().takeIf { stepBegan }
        earlierUsage = earlierUsage.plusOrNull(stepUsage)
        stepUsage = null
        stepBegan = false
        callsByIndex.clear()
        serverByIndex.clear()
        return step
    }

    /** Calls without a result yet, in order. */
    @Synchronized
    fun unansweredCalls(): List<ToolCallRequest> {
        val answered = parts.filter { it.type == PartType.TOOL_RESULT }.mapNotNullTo(HashSet()) { it.callId }
        return parts.filter { it.type == PartType.TOOL_CALL && it.callId != null && it.callId !in answered }.map {
            ToolCallRequest(it.callId!!, it.toolName.orEmpty(), it.finalArgs ?: it.args.toString())
        }
    }

    /** Adds or replaces the result of [call]. */
    @Synchronized
    fun putResult(call: ToolCallRequest, status: ToolRunStatus, content: String, resultJson: String? = null) {
        val part =
            parts.lastOrNull { it.type == PartType.TOOL_RESULT && it.callId == call.callId }
                ?: Part(ids.newId(), PartType.TOOL_RESULT).also {
                    it.closed = true
                    parts += it
                }
        part.callId = call.callId
        part.toolName = call.name
        part.text.setLength(0)
        part.text.append(content)
        part.status = status
        part.isError = status != ToolRunStatus.OK
        part.resultJson = resultJson
        version++
    }

    /** Continues a stored reply: its parts and usage. A result still marked running is now unknown. */
    @Synchronized
    fun seed(stored: List<MessagePart>, storedUsage: TokenUsage?) {
        parts.clear()
        for (p in stored.sortedBy { it.idx }) {
            parts +=
                Part(p.id, p.type).apply {
                    text.append(p.text.orEmpty())
                    signature = p.signature
                    replay =
                        p.replayFormat?.let { ProviderReplay(it, p.replayModelId.orEmpty(), p.replayJson.orEmpty()) }
                    closed = true
                    callId = p.toolCallId
                    toolName = p.toolName
                    finalArgs = p.toolArgsJson
                    isError = p.isError
                    status = p.toolStatus
                    resultJson = p.toolResultJson
                    citations = p.citationsJson
                    if (type == PartType.TOOL_RESULT && status == ToolRunStatus.RUNNING) {
                        status = ToolRunStatus.UNKNOWN
                        isError = true
                        text.setLength(0)
                        text.append(ToolTranscript.UNKNOWN)
                    }
                }
        }
        earlierUsage = storedUsage
        version++
    }

    @Synchronized
    fun parts(): List<MessagePart> = parts.filter {
        it.text.isNotEmpty() || it.replay != null || it.type == PartType.TOOL_CALL || it.type == PartType.TOOL_RESULT ||
            it.type == PartType.SERVER_TOOL_CALL || it.type == PartType.SERVER_TOOL_RESULT
    }.mapIndexed { index, p ->
        MessagePart(
            id = p.id,
            messageId = messageId,
            idx = index,
            type = p.type,
            text = p.text.toString().takeIf { p.type != PartType.TOOL_CALL },
            citationsJson = p.citations,
            signature = p.signature,
            replayFormat = p.replay?.apiFormat,
            replayModelId = p.replay?.modelId,
            replayJson = p.replay?.json,
            toolCallId = p.callId,
            toolName = p.toolName,
            toolArgsJson =
                when (p.type) {
                    PartType.TOOL_CALL -> p.finalArgs ?: p.args.toString()
                    PartType.SERVER_TOOL_CALL -> p.finalArgs
                    else -> null
                },
            toolResultJson = p.resultJson,
            isError = p.isError,
            toolStatus = p.status
        )
    }

    private fun newServerCall(id: String, name: String) = Part(ids.newId(), PartType.SERVER_TOOL_CALL).also {
        it.callId = id
        it.toolName = name
        it.closed = true
        parts += it
    }

    private fun fieldOf(inputJson: String, key: String): String = try {
        (DOMAIN_JSON.parseToJsonElement(inputJson) as? JsonObject)?.get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
    } catch (e: IllegalArgumentException) {
        ""
    }

    private fun newCall(id: String, name: String) = Part(ids.newId(), PartType.TOOL_CALL).also {
        it.callId = id
        it.toolName = name
        it.closed = true
        parts += it
    }

    private fun open(type: PartType): Part {
        parts.lastOrNull()?.takeIf { it.type == type && !it.closed }?.let { return it }
        return Part(ids.newId(), type).also { parts += it }
    }
}
