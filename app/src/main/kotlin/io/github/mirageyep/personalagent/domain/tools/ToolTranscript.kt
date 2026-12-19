package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus

/**
 * Turns one stored reply with tool parts into the assistant and tool messages a provider expects (PLAN §9.2.5).
 * Every call is followed by exactly one result, in call order: providers reject a request with an unanswered call. A
 * call that never ran gets [NOT_RUN], one that was running when the app closed [UNKNOWN]. These texts never change,
 * so requests stay byte-stable.
 */
object ToolTranscript {
    const val NOT_RUN = "Not run: the reply stopped before this call ran."
    const val UNKNOWN =
        "Result unknown: Cupcake closed while this call ran. Check the current state before continuing."

    private val TOOL_TYPES =
        setOf(PartType.TOOL_CALL, PartType.TOOL_RESULT, PartType.SERVER_TOOL_CALL, PartType.SERVER_TOOL_RESULT)

    /** Client or server tool parts (web search counts). */
    fun hasToolParts(message: Message): Boolean = message.parts.any { it.type in TOOL_TYPES }

    /** Tool parts, or text with a provider block (cited search text): such replies go through [toLlmMessages]. */
    fun needsTranscript(message: Message): Boolean =
        hasToolParts(message) || message.parts.any { it.type == PartType.TEXT && it.replayFormat != null }

    /**
     * With [replayCalls] false (tools are not offered in this request), calls lose their replay data, so adapters send
     * them and their results as plain text: providers reject tool blocks in a request without tools.
     *
     * A server call without its result in [parts] is left out (a stopped reply: the API rejects an unanswered server
     * call), unless [keepOpenServerCalls], for the reply being generated, whose paused content must go back unchanged.
     */
    fun toLlmMessages(
        parts: List<MessagePart>,
        replayThinking: Boolean,
        replayCalls: Boolean = true,
        keepOpenServerCalls: Boolean = false
    ): List<LlmMessage> {
        val sorted = parts.sortedBy { it.idx }
        val serverResults = sorted.filter {
            it.type == PartType.SERVER_TOOL_RESULT
        }.mapNotNullTo(HashSet()) { it.toolCallId }
        val results = sorted.filter { it.type == PartType.TOOL_RESULT && it.toolCallId != null }
            .associateBy { it.toolCallId!! }
        val out = ArrayList<LlmMessage>()
        var assistant = ArrayList<LlmPart>()
        var calls = ArrayList<MessagePart>()

        fun flush() {
            if (assistant.any { it !is LlmPart.Thinking }) out += LlmMessage(LlmRole.ASSISTANT, assistant)
            if (calls.isNotEmpty()) out += LlmMessage(LlmRole.TOOL, calls.map { resultFor(it, results[it.toolCallId]) })
            assistant = ArrayList()
            calls = ArrayList()
        }

        // Results are saved after all calls of a step, so the first part after a result starts the next step. Thinking
        // between calls of one step (Anthropic interleaves it) stays in that step.
        var stepDone = false
        for (part in sorted) {
            if (part.type == PartType.TOOL_RESULT) {
                if (calls.isNotEmpty()) stepDone = true
                continue
            }
            if (part.type == PartType.IMAGE) continue
            if (stepDone) {
                flush()
                stepDone = false
            }
            when (part.type) {
                PartType.THINKING -> if (replayThinking) {
                    assistant += LlmPart.Thinking(part.text.orEmpty(), part.signature, part.replay())
                }

                PartType.TEXT -> if (!part.text.isNullOrEmpty() || part.replayFormat != null) {
                    assistant += LlmPart.Text(part.text.orEmpty(), part.replay())
                }

                PartType.SERVER_TOOL_CALL -> {
                    val id = part.toolCallId ?: continue
                    if (keepOpenServerCalls || id in serverResults) {
                        assistant +=
                            LlmPart.ServerToolCall(
                                id,
                                part.toolName.orEmpty(),
                                part.toolArgsJson ?: "{}",
                                part.text.orEmpty(),
                                part.replay()
                            )
                    }
                }

                PartType.SERVER_TOOL_RESULT ->
                    assistant +=
                        LlmPart.ServerToolResult(
                            part.toolCallId.orEmpty(),
                            part.toolName.orEmpty(),
                            part.text.orEmpty(),
                            part.replay()
                        )

                PartType.TOOL_CALL -> {
                    val id = part.toolCallId ?: continue
                    assistant +=
                        LlmPart.ToolCall(
                            id,
                            part.toolName.orEmpty(),
                            part.toolArgsJson ?: "{}",
                            if (replayCalls) part.replay() else null
                        )
                    calls += part
                }

                else -> Unit
            }
        }
        flush()
        return out
    }

    private fun resultFor(call: MessagePart, result: MessagePart?): LlmPart.ToolResult {
        val id = call.toolCallId!!
        return when {
            result == null -> LlmPart.ToolResult(id, NOT_RUN, isError = true)
            result.toolStatus == ToolRunStatus.RUNNING -> LlmPart.ToolResult(id, UNKNOWN, isError = true)
            else -> LlmPart.ToolResult(id, result.text?.ifEmpty { null } ?: NOT_RUN, result.isError)
        }
    }

    private fun MessagePart.replay(): ProviderReplay? {
        val format = replayFormat ?: return null
        return ProviderReplay(format, replayModelId.orEmpty(), replayJson.orEmpty())
    }
}
