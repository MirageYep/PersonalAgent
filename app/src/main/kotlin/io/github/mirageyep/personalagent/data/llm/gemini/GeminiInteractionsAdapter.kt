package io.github.mirageyep.personalagent.data.llm.gemini

import io.github.mirageyep.personalagent.data.llm.ChatAdapter
import io.github.mirageyep.personalagent.data.llm.ErrorMapper
import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.HttpSupport.channel
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.int
import io.github.mirageyep.personalagent.data.llm.mergedWith
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.sse.sseEvents
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Google's Interactions API (PLAN §4.3 D, §9.4.21), stateless: `store: false`, every request carries the whole window,
 * and every finished step is kept as received for replay (see [InteractionsInput]).
 */
class GeminiInteractionsAdapter(private val client: HttpClient) : ChatAdapter {
    override val format = ApiFormat.GEMINI_INTERACTIONS

    override fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent> {
        val provider = target.provider.provider
        val body = buildBody(target.model, request).mergedWith(provider.extraBody)
        return HttpSupport.postStreaming(
            client = client,
            url = UrlPolicy.join(provider.baseUrl, PATH),
            resolved = target.provider,
            body = body,
            idleTimeoutMs = provider.options.streamIdleTimeoutSec * 1000L
        ) { response ->
            val state = StreamState(request.modelId)
            response.channel().sseEvents().collect { sse ->
                if (state.finished) return@collect
                val data = parseJsonOrNull(sse.data.trim()).obj() ?: return@collect // also `[DONE]`
                for (event in state.onEvent(data.str("event_type") ?: sse.event, data)) emit(event)
                state.failure?.let { throw it }
            }
            if (!state.finished) throw LlmError.Network(NetKind.INTERRUPTED)
        }
    }

    override suspend fun embed(provider: ResolvedProvider, request: EmbeddingRequest): EmbeddingResult =
        GeminiEmbeddings.embed(client, provider, request)

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> = listGeminiModels(client, provider)

    companion object {
        const val PATH = "interactions"

        /** The most a streamed reply can hold, thinking included; more needs Google's "long decode". */
        const val MAX_OUTPUT_TOKENS = 65_536

        /**
         * Sampling parameters are never sent: current models ignore or refuse them. Neither is `google_search`, whose
         * terms Cupcake cannot meet (PLAN §9.4.21).
         */
        fun buildBody(model: ModelConfig, request: ChatRequest): JsonObject {
            val caps = model.capabilities
            val effort =
                request.reasoningEffort?.takeIf {
                    caps.reasoning && it != ReasoningEffort.NONE && it in caps.reasoningEfforts
                }
            return buildJsonObject {
                put("model", request.modelId)
                request.system?.takeIf { it.isNotBlank() }?.let { put("system_instruction", it) }
                put("input", InteractionsInput.steps(request))
                if (request.tools.isNotEmpty()) {
                    putJsonArray("tools") {
                        for (t in request.tools) {
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    put("name", t.name)
                                    put("description", t.description)
                                    put(
                                        "parameters",
                                        parseJsonOrNull(t.parametersJson)
                                            ?: JsonObject(mapOf("type" to JsonPrimitive("object")))
                                    )
                                }
                            )
                        }
                    }
                }
                putJsonObject("generation_config") {
                    put("max_output_tokens", request.maxOutputTokens.coerceAtMost(MAX_OUTPUT_TOKENS))
                    if (effort != null) put("thinking_level", effort.value)
                    if (caps.reasoning && request.includeThinking) put("thinking_summaries", "auto")
                }
                put("store", false)
                put("stream", true)
            }
        }
    }

    /** One interaction's events (PLAN §9.4.21 stream mapping). */
    internal class StreamState(private val modelId: String) {
        /**
         * A step being received. No event carries the finished step, so it is put together from the object in
         * `step.start` and the deltas. Fields that are not known here stay in: they go back with the step.
         */
        private class Step(val start: JsonObject) {
            val type = start.str("type")
            var signature = start.str("signature")

            /** A thought's summary items, or an answer's contents before [openText]. */
            val items = ArrayList<JsonElement>()

            /** The answer's last text content, which deltas extend: its text is in [text]. */
            var openText: JsonObject? = null

            /** The answer's last text, a thought's whole summary or a call's arguments. */
            val text = StringBuilder()

            /** Something of this step was shown. */
            var shown = false
        }

        private val steps = HashMap<Int, Step>()
        private var started = false
        private var sawCall = false

        var finished = false
            private set

        /** Set by an interaction that ended as `failed`, thrown after the events before it are emitted. */
        var failure: LlmError? = null
            private set

        fun onEvent(type: String?, data: JsonObject): List<StreamEvent> {
            if (type == "error") throw ErrorMapper.fromStreamError(data.obj("error") ?: data)
            val out = ArrayList<StreamEvent>()
            if (!started) {
                started = true
                val interaction = data.obj("interaction")
                out += StreamEvent.Started(interaction?.str("id"), interaction?.str("model"))
            }
            val index = data.int("index") ?: 0
            when (type) {
                "step.start" -> data.obj("step")?.let { stepStart(index, it, out) }
                "step.delta" -> data.obj("delta")?.let { stepDelta(index, it, out) }
                "step.stop" -> stepStop(index, out)
                "interaction.completed" -> completed(data.obj("interaction"), out)
                else -> Unit // status updates and future events
            }
            return out
        }

        private fun stepStart(index: Int, start: JsonObject, out: MutableList<StreamEvent>) {
            val step = Step(start)
            when (step.type) {
                "thought" -> start.arr("summary").orEmpty().forEach { summary(step, it, out) }

                "model_output" -> {
                    val contents = start.arr("content").orEmpty().mapNotNull { it.obj() }
                    val last = contents.lastOrNull()?.takeIf { it.str("type") == "text" }
                    step.openText = last
                    step.text.append(last?.str("text").orEmpty())
                    step.items += if (last != null) contents.dropLast(1) else contents
                    answer(step, contents.joinToString("") { it.str("text").orEmpty() }, out)
                }

                "function_call" ->
                    out += StreamEvent.ToolCallStart(index, start.str("id").orEmpty(), start.str("name").orEmpty())

                else -> return // server tools, which are never asked for, and future steps
            }
            steps[index] = step
        }

        private fun stepDelta(index: Int, delta: JsonObject, out: MutableList<StreamEvent>) {
            val step = steps[index] ?: return
            when (delta.str("type")) {
                "text" -> {
                    val text = delta.str("text").orEmpty()
                    step.text.append(text)
                    answer(step, text, out)
                }

                "thought_summary" -> delta["content"]?.let { summary(step, it, out) }

                "thought_signature" -> delta.str("signature")?.let { step.signature = it }

                "arguments_delta" -> delta.str("arguments")?.takeIf { it.isNotEmpty() }?.let {
                    step.text.append(it)
                    out += StreamEvent.ToolCallDelta(index, it)
                }

                else -> Unit // annotations and media
            }
        }

        private fun answer(step: Step, text: String, out: MutableList<StreamEvent>) {
            if (text.isEmpty()) return
            step.shown = true
            out += StreamEvent.TextDelta(text)
        }

        /**
         * One item of a thought's summary. The docs call the deltas both new items and increments, so a blank line goes
         * only where a new headline would otherwise stick to the text before it. A `**` that ends an open headline
         * starts none.
         */
        private fun summary(step: Step, item: JsonElement, out: MutableList<StreamEvent>) {
            step.items += item
            val text = item.obj()?.str("text").orEmpty()
            if (text.isEmpty()) return
            val inHeadline = step.text.split("**").size % 2 == 0
            val newHeadline =
                text.startsWith("**") && !inHeadline && step.text.isNotEmpty() && !step.text.endsWith('\n')
            step.text.append(text)
            step.shown = true
            out += StreamEvent.ThinkingDelta(if (newHeadline) "\n\n" + text else text)
        }

        private fun stepStop(index: Int, out: MutableList<StreamEvent>) {
            val step = steps.remove(index) ?: return
            when (step.type) {
                "thought" -> {
                    val summary = if (step.items.isEmpty()) emptyMap() else mapOf("summary" to JsonArray(step.items))
                    // Without its signature, the encrypted thought itself, a thought is only shown.
                    val replay = if (step.signature.isNullOrEmpty()) null else replay(step, summary)
                    if (replay != null || step.shown) out += StreamEvent.ThinkingComplete(null, replay)
                }

                "model_output" -> if (step.shown) {
                    val last =
                        if (step.text.isEmpty()) {
                            step.openText
                        } else {
                            val text = mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive("${step.text}"))
                            JsonObject(step.openText.orEmpty() + text)
                        }
                    val content = JsonArray(step.items + listOfNotNull(last))
                    out += StreamEvent.TextBlockEnd(emptyList(), replay(step, mapOf("content" to content)))
                }

                "function_call" -> {
                    sawCall = true
                    val arguments =
                        step.text.toString().ifBlank { step.start.obj("arguments")?.toString() ?: "{}" }
                    val parsed = parseJsonOrNull(arguments).obj()
                    out +=
                        StreamEvent.ToolCallComplete(
                            index,
                            step.start.str("id").orEmpty(),
                            step.start.str("name").orEmpty(),
                            arguments,
                            // Broken arguments cannot go back as the object the API expects.
                            parsed?.let { replay(step, mapOf("arguments" to it)) }
                        )
                }
            }
        }

        private fun replay(step: Step, received: Map<String, JsonElement>): ProviderReplay {
            val signature = step.signature?.let { mapOf("signature" to JsonPrimitive(it)) }.orEmpty()
            val raw = JsonObject(step.start + received + signature)
            return ProviderReplay(ApiFormat.GEMINI_INTERACTIONS, modelId, raw.toString())
        }

        private fun completed(interaction: JsonObject?, out: MutableList<StreamEvent>) {
            finished = true
            val status = interaction?.str("status")
            val failed = status == "failed"
            // The docs do not say whether a step that ran into the output limit still gets its `step.stop`.
            if (!failed) steps.keys.sorted().forEach { stepStop(it, out) }
            val usage = interaction?.obj("usage")?.let(::usage)
            if (usage != null) out += StreamEvent.UsageUpdate(usage)
            if (failed) {
                val error = interaction.arr("errors")?.firstOrNull().obj()
                failure = ErrorMapper.fromStreamError(error ?: JsonObject(mapOf("code" to JsonPrimitive("api_error"))))
                return
            }
            val reason =
                when (status) {
                    "completed" -> if (sawCall) StopReason.TOOL_USE else StopReason.END_TURN
                    "requires_action" -> StopReason.TOOL_USE
                    "incomplete", "requires_continuation" -> StopReason.MAX_TOKENS
                    else -> StopReason.UNKNOWN
                }
            out += StreamEvent.Completed(reason, usage)
        }

        /** Input counts cached tokens too; output comes without the thinking tokens, which cost the same. */
        private fun usage(u: JsonObject): TokenUsage {
            val output = u.int("total_output_tokens")
            val thoughts = u.int("total_thought_tokens")
            return TokenUsage(
                inputTokens = u.int("total_input_tokens"),
                outputTokens = if (output == null && thoughts == null) null else (output ?: 0) + (thoughts ?: 0),
                cacheReadTokens = u.int("total_cached_tokens"),
                reasoningTokens = thoughts
            )
        }
    }
}
