package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus

/** Text from the web in a chat: pages `web_fetch` read and web search results (PLAN §9.3.11). */
object WebContent {
    fun isWeb(part: MessagePart): Boolean = part.type == PartType.SERVER_TOOL_RESULT ||
        (
            part.type == PartType.TOOL_RESULT && part.toolName == EverydayTools.WEB_FETCH &&
                part.toolStatus == ToolRunStatus.OK
            )

    fun inMessages(messages: List<Message>): Boolean = messages.any { m -> m.parts.any(::isWeb) }

    fun inParts(parts: List<MessagePart>): Boolean = parts.any(::isWeb)
}
