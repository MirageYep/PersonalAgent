package io.github.mirageyep.personalagent.domain.tools.web

import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Web addresses that came into a chat from outside the model (PLAN §9.3.4): from the user, from pages and searches, and
 * from notes and files. `web_fetch` asks for any other address, so a page cannot steer the model into building one with
 * private data in it. The model's own words never count, also not when a tool repeats them (DEC-023).
 */
object KnownUrls {
    private val URL = Regex("""https?://[^\s<>"'`{}|\\^\[\]]+""", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?)"
    private val changesFiles = setOf(CodingTools.EDIT_FILE, CodingTools.WRITE_FILE)

    /** The form addresses are compared in, or null for one `web_fetch` would refuse anyway. */
    fun normalize(url: String): String? = (WebUrlRules.check(url, allowLocal = true) as? WebUrl.Ok)?.url

    /** The addresses in one text. */
    fun inText(text: String): Set<String> = addresses(text).mapNotNullTo(HashSet(), ::normalize)

    /** The addresses in [messages], then in [reply], the parts of the one being written. */
    fun of(messages: List<Message>, reply: List<MessagePart> = emptyList()): Set<String> {
        val chat = Chat()
        messages.forEach { if (it.role == MessageRole.USER) chat.question(it.parts) else chat.reply(it.parts) }
        chat.reply(reply)
        return chat.known
    }

    /** Reads a chat in order, so an address the model was given stays known when it copies it later. */
    private class Chat {
        val known = HashSet<String>()

        /** What the model wrote in its calls so far, as [letters]. */
        private val written = StringBuilder()

        /** From then on a file may hold an address the model put together in several edits. */
        private var filesChanged = false

        fun question(parts: List<MessagePart>) =
            parts.filter { it.type == PartType.TEXT || it.type == PartType.FILE }.forEach { trust(it.text) }

        fun reply(parts: List<MessagePart>) {
            for (p in parts.sortedBy { it.idx }) {
                when (p.type) {
                    PartType.TOOL_CALL, PartType.SERVER_TOOL_CALL -> {
                        wordsOf(p).forEach { written.append(letters(it)) }
                        if (p.toolName in changesFiles) filesChanged = true
                    }

                    PartType.TOOL_RESULT -> toolResult(p)

                    // A provider's search also opens pages, whose address the model chose.
                    PartType.SERVER_TOOL_RESULT -> addNotWritten(p.toolResultJson)

                    PartType.TEXT -> trust(p.citationsJson)

                    else -> Unit
                }
            }
        }

        private fun toolResult(result: MessagePart) = when {
            // Opened, or there would be no details: its address was known or allowed, and the page is not the model's.
            result.toolName == EverydayTools.WEB_FETCH && result.toolResultJson != null -> {
                trust(result.text)
                trust(result.toolResultJson)
            }

            // Tools that save or run something answer with what the model gave them.
            ToolCatalog.kind(result.toolName) != ToolKind.READ -> Unit

            result.toolName in CodingTools.names && filesChanged -> Unit

            else -> addNotWritten(result.text)
        }

        private fun trust(text: String?) = add(addresses(text))

        private fun addNotWritten(text: String?) = add(addresses(text).filter { written.indexOf(letters(it)) < 0 })

        private fun add(addresses: List<String>) {
            addresses.mapNotNullTo(known, ::normalize)
        }
    }

    private fun addresses(text: String?): List<String> =
        URL.findAll(text.orEmpty()).map { it.value.trimEnd { c -> c in TRAILING } }.toList()

    /** What is left when a tool shortens, quotes or reformats a text. */
    private fun letters(text: String): String = text.filter { it.isLetterOrDigit() }.lowercase()

    /** The texts in a call: the tool's name and its arguments, unescaped (or as they are when they are not JSON). */
    private fun wordsOf(call: MessagePart): List<String> {
        val args = call.toolArgsJson.orEmpty()
        val texts =
            try {
                textsIn(Json.parseToJsonElement(args))
            } catch (e: SerializationException) {
                listOf(args)
            }
        return texts + call.toolName.orEmpty()
    }

    private fun textsIn(element: JsonElement): List<String> = when (element) {
        is JsonPrimitive -> listOf(element.content)
        is JsonArray -> element.flatMap(::textsIn)
        is JsonObject -> element.flatMap { (name, value) -> textsIn(value) + name }
    }
}
