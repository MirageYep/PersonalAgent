package io.github.mirageyep.personalagent.data.llm.gemini

import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The `input` steps of an Interactions request, with the replay rule applied (PLAN §9.4.21):
 * - a model step goes back as received only to the same format and model, and only when the request replays thinking;
 *   otherwise the history is flat: plain text, with calls and their results written out;
 * - a thought goes back whenever it has its signature: Google asks for every thought of the conversation;
 * - a result goes back as `function_result` only if its call went back raw.
 */
internal object InteractionsInput {
    fun steps(request: ChatRequest): JsonArray {
        val input = Builder(request)
        for (message in request.messages) {
            if (message.role == LlmRole.ASSISTANT) input.assistant(message.parts) else input.user(message.parts)
        }
        return input.build()
    }

    private class Builder(private val request: ChatRequest) {
        private val steps = ArrayList<JsonObject>()

        /** Contents of the `user_input` step being put together. */
        private val userContent = ArrayList<JsonObject>()

        /** Flat text of the `model_output` step being put together. */
        private val modelText = StringBuilder()

        /** Ids of the calls that went back raw. */
        private val rawCalls = HashSet<String>()

        /** Tool names by call id, which every raw result repeats. */
        private val callNames = HashMap<String, String>()

        fun user(parts: List<LlmPart>) {
            for (part in parts) {
                when (part) {
                    is LlmPart.Text -> if (part.text.isNotEmpty()) addUser(text(part.text))
                    is LlmPart.Image -> addUser(image(part))
                    is LlmPart.ToolResult -> addResult(part)
                    else -> Unit
                }
            }
        }

        fun assistant(parts: List<LlmPart>) {
            var previousWasText = false
            for (part in parts) {
                when (part) {
                    is LlmPart.Thinking ->
                        raw(part.replay)?.takeIf { !it.str("signature").isNullOrEmpty() }?.let(::addStep)

                    is LlmPart.Text -> {
                        val step = raw(part.replay)
                        when {
                            step != null -> addStep(step)

                            // Text parts next to each other are one text (a cited answer comes in pieces).
                            previousWasText -> addModel(part.text, separator = "")

                            else -> addModel(part.text)
                        }
                    }

                    is LlmPart.ToolCall -> {
                        val step = raw(part.replay)
                        callNames[part.id] = part.name
                        if (step != null) {
                            rawCalls += part.id
                            addStep(step)
                        } else {
                            rawCalls -= part.id
                            addModel("[Called tool ${part.name} with ${part.argumentsJson}]")
                        }
                    }

                    // Other providers' searches: Google's own search is never offered.
                    is LlmPart.ServerToolCall -> addModel(part.flat)

                    is LlmPart.ServerToolResult -> addModel(part.flat)

                    else -> Unit
                }
                previousWasText = part is LlmPart.Text
            }
        }

        fun build(): JsonArray {
            closeOpenStep()
            return JsonArray(steps)
        }

        private fun raw(replay: ProviderReplay?): JsonObject? {
            if (replay == null || !request.replayThinking) return null
            if (!replay.matches(ApiFormat.GEMINI_INTERACTIONS, request.modelId)) return null
            return parseJsonOrNull(replay.json).obj()
        }

        private fun addResult(result: LlmPart.ToolResult) {
            if (result.callId !in rawCalls) {
                addUser(text("[Tool ${if (result.isError) "error" else "result"}: ${result.content}]"))
                return
            }
            addStep(
                buildJsonObject {
                    put("type", "function_result")
                    put("call_id", result.callId)
                    put("name", callNames.getValue(result.callId))
                    putJsonArray("result") { add(text(result.content)) }
                    if (result.isError) put("is_error", true)
                }
            )
        }

        private fun addStep(step: JsonObject) {
            closeOpenStep()
            steps += step
        }

        private fun addUser(content: JsonObject) {
            if (modelText.isNotEmpty()) closeOpenStep()
            userContent += content
        }

        private fun addModel(text: String, separator: String = "\n\n") {
            if (text.isEmpty()) return
            if (userContent.isNotEmpty()) closeOpenStep()
            if (modelText.isNotEmpty()) modelText.append(separator)
            modelText.append(text)
        }

        /** At most one of the two is open at any time. */
        private fun closeOpenStep() {
            if (userContent.isNotEmpty()) {
                steps += step("user_input", userContent.toList())
                userContent.clear()
            }
            if (modelText.isNotEmpty()) {
                steps += step("model_output", listOf(text(modelText.toString())))
                modelText.setLength(0)
            }
        }

        private fun step(type: String, content: List<JsonObject>) = buildJsonObject {
            put("type", type)
            put("content", JsonArray(content))
        }

        private fun text(text: String) = buildJsonObject {
            put("type", "text")
            put("text", text)
        }

        private fun image(image: LlmPart.Image) = buildJsonObject {
            put("type", "image")
            put("data", image.base64)
            put("mime_type", image.mimeType)
        }
    }
}
