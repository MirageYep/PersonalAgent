package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus

/**
 * Text from the web in a chat (PLAN §9.3.11): pages `web_fetch` read, web search results, and what commands such as
 * `curl` fetched (DEC-023).
 */
object WebContent {
    private val RAN = setOf(ToolRunStatus.OK, ToolRunStatus.TIMED_OUT, ToolRunStatus.CANCELLED)

    fun inMessages(messages: List<Message>): Boolean = messages.any { inParts(it.parts) }

    fun inParts(parts: List<MessagePart>): Boolean = parts.any { p ->
        when {
            p.type == PartType.SERVER_TOOL_RESULT -> true
            p.type != PartType.TOOL_RESULT -> false
            p.toolName == EverydayTools.WEB_FETCH -> p.toolStatus == ToolRunStatus.OK
            p.toolName == CodingTools.RUN_SHELL -> p.toolStatus in RAN && readsWeb(p, parts)
            else -> false
        }
    }

    private fun readsWeb(result: MessagePart, parts: List<MessagePart>): Boolean {
        val call = parts.firstOrNull { it.type == PartType.TOOL_CALL && it.toolCallId == result.toolCallId }
        val command =
            try {
                ToolArgs.parse(call?.toolArgsJson.orEmpty()).string("command")
            } catch (e: BadArgs) {
                null
            }
        return command != null && CommandRisks.readsWeb(command)
    }
}
