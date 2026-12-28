package io.github.mirageyep.personalagent.data.llm.openai

import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.SettingsChange
import io.github.mirageyep.personalagent.domain.llm.changes
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The `input` items of a Responses request after the system prompt, with the replay rule applied (PLAN §9.4.20):
 * - an output item goes back as received only to the same format and model, and only when the request replays
 *   thinking; otherwise the history is flat (text, `flat` search text, flattened or id-less calls);
 * - a reasoning item goes back only with its `encrypted_content` and only when the item that followed it goes back
 *   raw too (the API rejects a reasoning item without its follower);
 * - an item whose reasoning was left out loses its id (the API rejects an id without its reasoning), and a message or
 *   search item that would need its id goes as text instead.
 *
 * A new level or persona stands right before the question where it begins (PLAN §9.6.7), except a level at the first
 * question: nothing is documented about an update there, so [levelAtTop] goes to the top of the request.
 */
internal object ResponsesInput {
    /** The level a changed first question asks for; null when the request keeps the one it has. */
    fun levelAtTop(request: ChatRequest): ReasoningEffort? = changes(request)[firstQuestion(request)]?.level

    private fun firstQuestion(request: ChatRequest) = request.messages.indexOfFirst { it.role == LlmRole.USER }

    /** By the index of the question. */
    private fun changes(request: ChatRequest): Map<Int, SettingsChange> =
        request.start?.changes(request.messages.map { it.settings }).orEmpty()
            .mapIndexedNotNull { i, change -> change?.let { i to it } }.toMap()

    private fun change(change: SettingsChange, first: Boolean): List<JsonObject> = listOfNotNull(
        change.persona?.let { text ->
            buildJsonObject {
                put("role", "developer")
                put("content", text)
            }
        },
        change.level?.takeIf { !first }?.let { level ->
            buildJsonObject {
                put("type", "configuration_update")
                putJsonObject("reasoning") { put("effort", level.value) }
            }
        }
    )

    fun items(request: ChatRequest): JsonArray = buildJsonArray {
        val flattenedCalls = HashSet<String>()
        val changes = changes(request)
        val firstQuestion = firstQuestion(request)
        for ((index, message) in request.messages.withIndex()) {
            changes[index]?.let { change(it, first = index == firstQuestion).forEach(::add) }
            when (message.role) {
                LlmRole.USER -> user(message.parts, flattenedCalls).forEach(::add)

                LlmRole.ASSISTANT -> Assistant(request, flattenedCalls).items(message.parts).forEach(::add)

                LlmRole.TOOL -> message.parts.filterIsInstance<LlmPart.ToolResult>().forEach {
                    add(toolResult(it, flattenedCalls))
                }
            }
        }
    }

    /** One user message for its text and images, in order; tool results become their own items. */
    private fun user(parts: List<LlmPart>, flattenedCalls: Set<String>): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        val content = ArrayList<JsonObject>()
        for (part in parts) {
            when (part) {
                is LlmPart.Text -> if (part.text.isNotEmpty()) content += inputText(part.text)

                is LlmPart.Image ->
                    content +=
                        buildJsonObject {
                            put("type", "input_image")
                            put("image_url", "data:${part.mimeType};base64,${part.base64}")
                        }

                is LlmPart.ToolResult -> out += toolResult(part, flattenedCalls)

                else -> Unit
            }
        }
        if (content.isNotEmpty()) {
            out +=
                buildJsonObject {
                    put("role", "user")
                    if (content.all { it.str("type") == "input_text" }) {
                        put("content", content.joinToString("\n\n") { it.str("text").orEmpty() })
                    } else {
                        put("content", JsonArray(content))
                    }
                }
        }
        return out
    }

    private fun toolResult(r: LlmPart.ToolResult, flattenedCalls: Set<String>): JsonObject =
        if (r.callId in flattenedCalls) {
            buildJsonObject {
                put("role", "user")
                put("content", "[Tool ${if (r.isError) "error" else "result"}: ${r.content}]")
            }
        } else {
            buildJsonObject {
                put("type", "function_call_output")
                put("call_id", r.callId)
                put("output", r.content)
            }
        }

    private fun inputText(text: String) = buildJsonObject {
        put("type", "input_text")
        put("text", text)
    }

    /** One assistant message: raw items in their place, text between them as assistant messages. */
    private class Assistant(private val request: ChatRequest, private val flattenedCalls: MutableSet<String>) {
        private val out = ArrayList<JsonObject>()
        private val text = StringBuilder()
        private var previousWasText = false
        private val rawServerCalls = HashSet<String>()

        /** Null before any thinking part; then whether the latest thinking part went back raw. */
        private var lastThinkingSent: Boolean? = null

        fun items(parts: List<LlmPart>): List<JsonObject> {
            for ((i, part) in parts.withIndex()) {
                when (part) {
                    is LlmPart.Thinking -> {
                        val item = raw(part.replay)?.takeIf {
                            !it.str("encrypted_content").isNullOrEmpty() && followerSentRaw(parts, i)
                        }
                        if (item != null) {
                            flush()
                            out += item
                        }
                        lastThinkingSent = item != null
                    }

                    is LlmPart.Text -> {
                        val item = raw(part.replay)?.takeIf { lastThinkingSent != false }
                        if (item != null) {
                            flush()
                            out += item
                        } else {
                            if (previousWasText) text.append(part.text) else appendSeparated(part.text)
                        }
                    }

                    is LlmPart.ToolCall -> {
                        val item = raw(part.replay)
                        when {
                            item != null -> {
                                flush()
                                out += if (lastThinkingSent == false) JsonObject(item - "id") else item
                            }

                            part.replay?.matches(ApiFormat.OPENAI_RESPONSES, request.modelId) == true -> {
                                flush()
                                out += functionCall(part)
                            }

                            else -> {
                                flattenedCalls += part.id
                                appendSeparated("[Called tool ${part.name} with ${part.argumentsJson}]")
                            }
                        }
                    }

                    is LlmPart.ServerToolCall -> {
                        val item = serverRaw(part)?.takeIf { lastThinkingSent != false }
                        if (item != null) {
                            flush()
                            out += item
                            rawServerCalls += part.id
                        } else {
                            appendSeparated(part.flat)
                        }
                    }

                    // The call item holds the result, so nothing goes after a raw call.
                    is LlmPart.ServerToolResult -> if (part.toolUseId !in rawServerCalls) appendSeparated(part.flat)

                    else -> Unit
                }
                previousWasText = part is LlmPart.Text
            }
            flush()
            return out
        }

        /** Whether the next part that is not thinking goes back raw (so a reasoning item keeps its follower). */
        private fun followerSentRaw(parts: List<LlmPart>, index: Int): Boolean =
            when (val next = parts.drop(index + 1).firstOrNull { it !is LlmPart.Thinking }) {
                is LlmPart.Text -> raw(next.replay) != null
                is LlmPart.ToolCall -> raw(next.replay) != null
                is LlmPart.ServerToolCall -> serverRaw(next) != null
                else -> false
            }

        private fun raw(replay: ProviderReplay?): JsonObject? {
            if (replay == null || !request.replayThinking) return null
            if (!replay.matches(ApiFormat.OPENAI_RESPONSES, request.modelId)) return null
            return parseJsonOrNull(replay.json).obj()
        }

        /** Search items go back raw only with the tool offered (PLAN §9.4.20). */
        private fun serverRaw(part: LlmPart.ServerToolCall): JsonObject? =
            if (request.webSearch == null) null else raw(part.replay)

        private fun functionCall(part: LlmPart.ToolCall) = buildJsonObject {
            put("type", "function_call")
            put("call_id", part.id)
            put("name", part.name)
            put("arguments", part.argumentsJson)
        }

        private fun appendSeparated(s: String) {
            if (s.isEmpty()) return
            if (text.isNotEmpty()) text.append("\n\n")
            text.append(s)
        }

        private fun flush() {
            if (text.isEmpty()) return
            out +=
                buildJsonObject {
                    put("role", "assistant")
                    put("content", JsonPrimitive(text.toString()))
                }
            text.setLength(0)
        }
    }
}
