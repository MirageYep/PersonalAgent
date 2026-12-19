package io.github.mirageyep.personalagent.data.llm.openai

import io.github.mirageyep.personalagent.data.llm.ChatAdapter
import io.github.mirageyep.personalagent.data.llm.ErrorMapper
import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.HttpSupport.channel
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.int
import io.github.mirageyep.personalagent.data.llm.mergedWith
import io.github.mirageyep.personalagent.data.llm.num
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.sse.sseEvents
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.UrlCheck
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningDialect
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * OpenAI-compatible Chat Completions (PLAN §4.3 B): OpenAI, Gemini's OpenAI endpoint, OpenRouter, DeepSeek,
 * Ollama, LM Studio, vLLM and custom servers. Differences are expressed through [ProviderOptions]
 * (system role, max-tokens field, stream usage, reasoning dialect) rather than per-vendor code.
 */
class OpenAiChatAdapter(private val client: HttpClient) : ChatAdapter {
    override val format = ApiFormat.OPENAI_CHAT

    override fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent> {
        val provider = target.provider.provider
        val body =
            buildBody(
                target.model,
                provider.options,
                request,
                replaysReasoning(provider)
            ).mergedWith(provider.extraBody)
        return HttpSupport.postStreaming(
            client = client,
            url = UrlPolicy.join(provider.baseUrl, provider.options.chatPath),
            resolved = target.provider,
            body = body,
            idleTimeoutMs = provider.options.streamIdleTimeoutSec * 1000L
        ) { response ->
            val state = StreamState(request.modelId)
            response.channel().sseEvents().collect { sse ->
                if (state.done) return@collect
                val data = sse.data.trim()
                if (data == "[DONE]") {
                    emitAll(state.finish())
                    return@collect
                }
                val json = parseJsonOrNull(data).obj() ?: return@collect
                emitAll(state.onChunk(json))
            }
            if (!state.done) {
                if (!state.sawFinishReason) throw LlmError.Network(NetKind.INTERRUPTED)
                emitAll(state.finish()) // some servers end without [DONE]
            }
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<StreamEvent>.emitAll(events: List<StreamEvent>) {
        for (e in events) emit(e)
    }

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> {
        val url = UrlPolicy.join(provider.provider.baseUrl, provider.provider.options.modelsPath)
        val root =
            parseJsonOrNull(HttpSupport.getJson(client, url, provider))
                ?: throw LlmError.Parse("Model list is not JSON")
        val items =
            root.obj()?.arr("data") ?: root.obj()?.arr("models") ?: root.arr()
                ?: throw LlmError.Parse("Model list has no data")
        return items.mapNotNull { it.obj()?.let(::parseModel) }
    }

    companion object {
        /** Keys of a streamed tool call that are not provider extras. */
        private val CALL_KEYS = setOf("index", "id", "type", "function")

        /** [ProviderOptions.replayReasoning], or on for DeepSeek, whose API rejects tool turns without it. */
        fun replaysReasoning(provider: Provider): Boolean = provider.options.replayReasoning
            ?: (
                provider.presetId == "deepseek" ||
                    (UrlPolicy.check(provider.baseUrl, allowInsecureHttp = true) as? UrlCheck.Ok)?.host ==
                    "api.deepseek.com"
                )

        fun buildBody(
            model: ModelConfig,
            options: ProviderOptions,
            request: ChatRequest,
            replayReasoning: Boolean = false
        ): JsonObject {
            val caps = model.capabilities
            val reasoningField = replayReasoning && request.tools.isNotEmpty() && request.replayThinking
            return buildJsonObject {
                put("model", request.modelId)
                put("messages", messages(options, request, reasoningField))
                put("stream", true)
                if (options.sendStreamUsage) putJsonObject("stream_options") { put("include_usage", true) }
                put(options.maxTokensField.ifBlank { "max_tokens" }, request.maxOutputTokens)
                val temperature = request.temperature
                if (temperature != null && caps.temperature) put("temperature", temperature)
                val effort = request.reasoningEffort
                val offOk = effort == ReasoningEffort.NONE && caps.canDisableReasoning
                val effortAllowed = caps.reasoning && effort != null && (effort in caps.reasoningEfforts || offOk)
                when (options.reasoningDialect) {
                    ReasoningDialect.NONE -> Unit

                    ReasoningDialect.OPENAI_EFFORT -> if (effortAllowed) put("reasoning_effort", effort.value)

                    ReasoningDialect.OPENROUTER ->
                        if (effortAllowed || (caps.reasoning && !request.includeThinking)) {
                            putJsonObject("reasoning") {
                                if (effortAllowed) {
                                    if (effort == ReasoningEffort.NONE) {
                                        put("enabled", false)
                                    } else {
                                        put("effort", effort.value)
                                    }
                                }
                                if (!request.includeThinking && effort != ReasoningEffort.NONE) put("exclude", true)
                            }
                        }
                }
                if (request.stop.isNotEmpty()) putJsonArray("stop") { request.stop.forEach { add(JsonPrimitive(it)) } }
                if (request.tools.isNotEmpty()) {
                    putJsonArray("tools") {
                        for (t in request.tools) {
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    putJsonObject("function") {
                                        put("name", t.name)
                                        put("description", t.description)
                                        put(
                                            "parameters",
                                            parseJsonOrNull(t.parametersJson)
                                                ?: JsonObject(mapOf("type" to JsonPrimitive("object")))
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        /**
         * Thinking is sent back only as DeepSeek's `reasoning_content`, and only when [reasoningField]: with tools, its
         * API requires it on every assistant turn; without tools it is ignored. Other servers get no thinking.
         */
        private fun messages(options: ProviderOptions, request: ChatRequest, reasoningField: Boolean): JsonArray =
            buildJsonArray {
                request.system?.takeIf { it.isNotBlank() }?.let { system ->
                    add(
                        buildJsonObject {
                            put("role", options.systemRole.ifBlank { "system" })
                            put("content", system)
                        }
                    )
                }
                val flattenedCalls = HashSet<String>()
                for (message in request.messages) {
                    when (message.role) {
                        LlmRole.USER -> userMessage(message.parts, flattenedCalls)?.let(::add)

                        LlmRole.ASSISTANT -> assistantMessage(
                            message.parts,
                            request.modelId,
                            flattenedCalls,
                            reasoningField
                        )?.let(::add)

                        LlmRole.TOOL -> toolMessages(message.parts, flattenedCalls).forEach(::add)
                    }
                }
            }

        private fun userMessage(parts: List<LlmPart>, flattenedCalls: Set<String>): JsonObject? {
            val content = ArrayList<JsonObject>()
            for (part in parts) {
                when (part) {
                    is LlmPart.Text -> if (part.text.isNotEmpty()) content += textPart(part.text)

                    is LlmPart.Image ->
                        content +=
                            buildJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:${part.mimeType};base64,${part.base64}") }
                            }

                    is LlmPart.ToolResult -> content += textPart(toolResultText(part))

                    else -> Unit
                }
            }
            if (content.isEmpty()) return null
            return buildJsonObject {
                put("role", "user")
                // Plain strings for text-only turns: some local servers reject content arrays.
                if (content.all { it.str("type") == "text" }) {
                    put("content", content.joinToString("\n\n") { it.str("text").orEmpty() })
                } else {
                    put("content", JsonArray(content))
                }
            }
        }

        private fun assistantMessage(
            parts: List<LlmPart>,
            modelId: String,
            flattenedCalls: MutableSet<String>,
            reasoningField: Boolean
        ): JsonObject? {
            val text = StringBuilder()
            val reasoning = StringBuilder()
            val calls = ArrayList<JsonObject>()
            var previousWasText = false
            for (part in parts) {
                when (part) {
                    // Adjacent text parts are blocks of one answer (cited web search text): joined as they are.
                    is LlmPart.Text -> if (previousWasText) text.append(part.text) else text.appendSeparated(part.text)

                    // Another provider's server tool (Anthropic web search) is always sent as text.
                    is LlmPart.ServerToolCall -> text.appendSeparated(part.flat)

                    is LlmPart.ServerToolResult -> text.appendSeparated(part.flat)

                    is LlmPart.Thinking ->
                        if (part.replay?.matches(ApiFormat.OPENAI_CHAT, modelId) == true) reasoning.append(part.text)

                    is LlmPart.ToolCall ->
                        if (part.replay?.matches(ApiFormat.OPENAI_CHAT, modelId) == true) {
                            val extra = parseJsonOrNull(part.replay.json).obj()?.obj("extra")
                            calls +=
                                buildJsonObject {
                                    put("id", part.id)
                                    put("type", "function")
                                    putJsonObject("function") {
                                        put("name", part.name)
                                        put("arguments", part.argumentsJson)
                                    }
                                    // Provider data such as Gemini's thought signature, sent back as received.
                                    extra?.forEach { (key, value) -> if (key !in CALL_KEYS) put(key, value) }
                                }
                        } else {
                            flattenedCalls += part.id
                            text.appendSeparated("[Called tool ${part.name} with ${part.argumentsJson}]")
                        }

                    else -> Unit
                }
                previousWasText = part is LlmPart.Text
            }
            if (text.isEmpty() && calls.isEmpty()) return null
            return buildJsonObject {
                put("role", "assistant")
                put(
                    "content",
                    if (text.isEmpty()) kotlinx.serialization.json.JsonNull else JsonPrimitive(text.toString())
                )
                if (reasoningField) put("reasoning_content", reasoning.toString())
                if (calls.isNotEmpty()) put("tool_calls", JsonArray(calls))
            }
        }

        private fun toolMessages(parts: List<LlmPart>, flattenedCalls: Set<String>): List<JsonObject> =
            parts.filterIsInstance<LlmPart.ToolResult>().map { r ->
                if (r.callId in flattenedCalls) {
                    buildJsonObject {
                        put("role", "user")
                        put("content", toolResultText(r))
                    }
                } else {
                    buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", r.callId)
                        put("content", r.content)
                    }
                }
            }

        private fun toolResultText(r: LlmPart.ToolResult) =
            "[Tool ${if (r.isError) "error" else "result"}: ${r.content}]"

        private fun textPart(text: String) = buildJsonObject {
            put("type", "text")
            put("text", text)
        }

        private fun StringBuilder.appendSeparated(s: String) {
            if (s.isEmpty()) return
            if (isNotEmpty()) append("\n\n")
            append(s)
        }

        /**
         * Generic `{id}` entries plus the metadata of OpenRouter (per-token string prices converted to per-MTok) and
         * DeepSeek (input types next to the id, nothing about tools).
         */
        internal fun parseModel(m: JsonObject): RemoteModel? {
            val id = m.str("id") ?: return null
            val pricing =
                m.obj("pricing")?.let { p ->
                    fun perMTok(key: String) = p.num(key)?.takeIf { it >= 0 }?.let { it * 1_000_000 }
                    ModelPricing(
                        perMTok("prompt"),
                        perMTok("completion"),
                        perMTok("input_cache_read"),
                        perMTok("input_cache_write")
                    )
                        .takeIf { it.inputPerMTok != null || it.outputPerMTok != null }
                }
            val modalities =
                (m.obj("architecture")?.arr("input_modalities") ?: m.arr("input_modalities"))?.mapNotNull {
                    (it as? JsonPrimitive)?.content
                }
            val params = m.arr("supported_parameters")?.mapNotNull { (it as? JsonPrimitive)?.content }
            val capabilities =
                if (params != null) {
                    val reasoning = "reasoning" in params || "include_reasoning" in params
                    ModelCapabilities(
                        vision = modalities?.contains("image") ?: false,
                        pdf = modalities?.contains("file") ?: false,
                        tools = "tools" in params,
                        reasoning = reasoning,
                        reasoningEfforts = if (reasoning) {
                            listOf(
                                ReasoningEffort.LOW,
                                ReasoningEffort.MEDIUM,
                                ReasoningEffort.HIGH
                            )
                        } else {
                            emptyList()
                        },
                        temperature = "temperature" in params,
                        structuredOutput = "structured_outputs" in params
                    )
                } else {
                    null
                }
            return RemoteModel(
                id = id,
                displayName = m.str("name") ?: m.str("display_name"),
                contextWindow = m.int("context_length") ?: m.int("context_window"),
                maxOutput = m.obj("top_provider")?.int("max_completion_tokens") ?: m.int("max_output_tokens"),
                capabilities = capabilities,
                pricing = pricing,
                vision = modalities?.contains("image")
            )
        }

        internal fun stopReason(value: String?): StopReason = when (value) {
            null -> StopReason.UNKNOWN
            "stop", "end_turn" -> StopReason.END_TURN
            "length", "max_tokens" -> StopReason.MAX_TOKENS
            "tool_calls", "function_call" -> StopReason.TOOL_USE
            "content_filter" -> StopReason.CONTENT_FILTER
            else -> StopReason.UNKNOWN
        }
    }

    /** Accumulates chunk deltas into normalized events. */
    internal class StreamState(private val modelId: String) {
        private class Call(var id: String, var name: String) {
            val args = StringBuilder()
            val extra = LinkedHashMap<String, JsonElement>()
        }

        private var started = false
        private var thinkingOpen = false
        private var reasoningKey = "reasoning_content"
        private val calls = sortedMapOf<Int, Call>()
        private var finishReason: String? = null
        private var usage: TokenUsage? = null
        var sawFinishReason = false
            private set
        var done = false
            private set

        fun onChunk(chunk: JsonObject): List<StreamEvent> {
            chunk.obj("error")?.let { throw ErrorMapper.fromStreamError(it) }
            val out = ArrayList<StreamEvent>()
            if (!started) {
                started = true
                out += StreamEvent.Started(chunk.str("id"), chunk.str("model"))
            }
            chunk.arr("choices")?.firstOrNull()?.obj()?.let { choice ->
                choice.obj("delta")?.let { delta ->
                    val key = if (delta.str("reasoning_content") != null) "reasoning_content" else "reasoning"
                    val reasoning = delta.str(key)
                    if (!reasoning.isNullOrEmpty()) {
                        thinkingOpen = true
                        reasoningKey = key
                        out += StreamEvent.ThinkingDelta(reasoning)
                    }
                    delta.str("content")?.takeIf { it.isNotEmpty() }?.let {
                        closeThinking(out)
                        out += StreamEvent.TextDelta(it)
                    }
                    delta.arr("tool_calls")?.forEach { tc -> toolCallDelta(tc.obj() ?: return@forEach, out) }
                }
                choice.str("finish_reason")?.let {
                    finishReason = it
                    sawFinishReason = true
                }
            }
            chunk.obj("usage")?.let { u ->
                val next =
                    TokenUsage(
                        inputTokens = u.int("prompt_tokens"),
                        outputTokens = u.int("completion_tokens"),
                        cacheReadTokens =
                            u.obj("prompt_tokens_details")?.int("cached_tokens") ?: u.int("prompt_cache_hit_tokens"),
                        cacheWriteTokens = u.obj("prompt_tokens_details")?.int("cache_write_tokens"),
                        reasoningTokens = u.obj("completion_tokens_details")?.int("reasoning_tokens"),
                        reportedCostUsd = u.num("cost")
                    )
                usage = usage?.mergedWith(next) ?: next
                out += StreamEvent.UsageUpdate(usage!!)
            }
            return out
        }

        fun finish(): List<StreamEvent> {
            if (done) return emptyList()
            done = true
            val out = ArrayList<StreamEvent>()
            closeThinking(out)
            for ((index, call) in calls) {
                val args = call.args.toString().ifBlank { "{}" }
                val raw =
                    buildJsonObject {
                        put("id", call.id)
                        put("name", call.name)
                        put("arguments", args)
                        if (call.extra.isNotEmpty()) put("extra", JsonObject(call.extra))
                    }
                out +=
                    StreamEvent.ToolCallComplete(
                        index,
                        call.id,
                        call.name,
                        args,
                        ProviderReplay(ApiFormat.OPENAI_CHAT, modelId, raw.toString())
                    )
            }
            out += StreamEvent.Completed(stopReason(finishReason), usage)
            return out
        }

        private fun closeThinking(out: MutableList<StreamEvent>) {
            if (thinkingOpen) {
                thinkingOpen = false
                // Bound to this model, so the text is sent back (as DeepSeek requires) only to the model that wrote it.
                val replay = buildJsonObject { put("field", reasoningKey) }
                out +=
                    StreamEvent.ThinkingComplete(
                        null,
                        ProviderReplay(ApiFormat.OPENAI_CHAT, modelId, replay.toString())
                    )
            }
        }

        private fun toolCallDelta(tc: JsonObject, out: MutableList<StreamEvent>) {
            closeThinking(out)
            val index = tc.int("index") ?: calls.size
            val fn = tc.obj("function")
            val existing = calls[index]
            if (existing == null) {
                val call = Call(tc.str("id") ?: "call_$index", fn?.str("name").orEmpty())
                calls[index] = call
                out += StreamEvent.ToolCallStart(index, call.id, call.name)
            } else {
                tc.str("id")?.let { existing.id = it }
                fn?.str("name")?.takeIf { it.isNotEmpty() && existing.name.isEmpty() }?.let { existing.name = it }
            }
            tc.forEach { (key, value) -> if (key !in CALL_KEYS) calls.getValue(index).extra[key] = value }
            fn?.str("arguments")?.takeIf { it.isNotEmpty() }?.let {
                calls.getValue(index).args.append(it)
                out += StreamEvent.ToolCallDelta(index, it)
            }
        }
    }
}
