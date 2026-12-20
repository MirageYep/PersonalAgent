package io.github.mirageyep.personalagent.domain.tools.web

import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.PartType

/**
 * Web addresses that appear in a chat (PLAN §9.3.4): in what the user wrote or attached, in tool results and in web
 * search results. `web_fetch` asks for any other address, so a page cannot steer the model into building an address
 * with private data in it. The model's own text does not count.
 */
object KnownUrls {
    private val URL = Regex("""https?://[^\s<>"'`{}|\\^\[\]]+""", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?)"

    /** The form addresses are compared in, or null for one `web_fetch` would refuse anyway. */
    fun normalize(url: String): String? = (WebUrlRules.check(url, allowLocal = true) as? WebUrl.Ok)?.url

    fun inText(text: String): Set<String> =
        URL.findAll(text).mapNotNull { normalize(it.value.trimEnd { c -> c in TRAILING }) }.toSet()

    fun of(messages: List<Message>): Set<String> = messages.flatMapTo(HashSet()) { m ->
        if (m.role == MessageRole.USER) {
            m.parts.filter {
                it.type == PartType.TEXT || it.type == PartType.FILE
            }.flatMap { inText(it.text.orEmpty()) }
        } else {
            ofParts(m.parts)
        }
    }

    /** Tool and search results of a reply. */
    fun ofParts(parts: List<MessagePart>): Set<String> = parts.flatMapTo(HashSet()) { p ->
        when (p.type) {
            PartType.TOOL_RESULT, PartType.SERVER_TOOL_RESULT -> inText(p.text.orEmpty()) +
                inText(p.toolResultJson.orEmpty())

            PartType.TEXT -> inText(p.citationsJson.orEmpty())

            else -> emptySet()
        }
    }
}
