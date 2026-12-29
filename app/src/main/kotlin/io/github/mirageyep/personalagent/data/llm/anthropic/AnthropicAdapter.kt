package io.github.mirageyep.personalagent.data.llm.anthropic

import io.github.mirageyep.personalagent.data.llm.ChatAdapter
import io.github.mirageyep.personalagent.data.llm.ErrorMapper
import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.HttpSupport.channel
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.bool
import io.github.mirageyep.personalagent.data.llm.int
import io.github.mirageyep.personalagent.data.llm.mergedWith
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.sse.sseEvents
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.data.llm.supported
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.Citation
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
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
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
 * Anthropic Messages API (PLAN §4.3 A), verified against the Claude API reference (2026-11-03 snapshot):
 * - `anthropic-version: 2026-10-21` rejects `temperature`/`top_p`/`top_k` on every model, so sampling parameters are
 *   only sent with older versions (compatible third-party endpoints use `2023-06-01`).
 * - Adaptive-thinking models take `thinking: {type: "adaptive", display: "summarized"}` (display defaults to
 *   "omitted" on current models, which would stream empty thinking) and `output_config.effort`.
 * - Thinking can be switched off with `{type: "disabled"}` only where the model allows it (Haiku 5.5 at effort
 *   high or below); elsewhere (Opus 5.5, Fable) effort NONE becomes the lowest supported effort.
 */
class AnthropicAdapter(private val client: HttpClient) : ChatAdapter {
    override val format = ApiFormat.ANTHROPIC_MESSAGES

    override fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent> {
        val options = target.provider.provider.options
        val body = buildBody(target.model, options, request).mergedWith(target.provider.provider.extraBody)
        return HttpSupport.postStreaming(
            client = client,
            url = endpoint(target.provider.provider.baseUrl, "messages"),
            resolved = target.provider,
            body = body,
            idleTimeoutMs = options.streamIdleTimeoutSec * 1000L,
            extraHeaders =
                buildMap {
                    put("anthropic-version", options.anthropicVersion)
                    if (AnthropicChanges.saysLevel(body)) put("anthropic-beta", AnthropicChanges.BETA)
                }
        ) { response ->
            val state = StreamState(request.modelId)
            response.channel().sseEvents().collect { sse ->
                val data = parseJsonOrNull(sse.data).obj() ?: return@collect
                for (event in state.onEvent(sse.event ?: data.str("type"), data)) emit(event)
                if (state.finished) return@collect
            }
            if (!state.finished) throw LlmError.Network(NetKind.INTERRUPTED)
        }
    }

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> {
        val version = provider.provider.options.anthropicVersion
        val result = ArrayList<RemoteModel>()
        var afterId: String? = null
        repeat(MAX_MODEL_PAGES) {
            val url =
                endpoint(provider.provider.baseUrl, "models") + "?limit=1000" + (afterId?.let { "&after_id=$it" } ?: "")
            val text = HttpSupport.getJson(client, url, provider, mapOf("anthropic-version" to version))
            val root = parseJsonOrNull(text).obj() ?: throw LlmError.Parse("Model list is not JSON")
            root.arr("data")?.mapNotNull { it.obj()?.let { m -> parseModel(m, version) } }?.let(result::addAll)
            if (root.bool("has_more") != true) return result
            afterId = root.str("last_id") ?: return result
        }
        return result
    }

    companion object {
        const val CURRENT_VERSION = "2026-10-21"
        private const val MAX_MODEL_PAGES = 10

        /** Models older than Opus 4.7 reject or ignore `thinking.display`. */
        private val NO_DISPLAY_MODELS = Regex("claude-(opus|sonnet|haiku)-4-[0-6]")

        /** `{base}/v1/{path}`; a base that already ends in `/v1` is not doubled. */
        fun endpoint(baseUrl: String, path: String): String {
            val base = baseUrl.trim().trimEnd('/')
            return if (base.endsWith("/v1")) UrlPolicy.join(base, path) else UrlPolicy.join(base, "v1/$path")
        }

        /** Sampling parameters were removed in API version 2026-10-21 (ISO dates compare as strings). */
        fun allowsSampling(version: String) = version < CURRENT_VERSION

        fun buildBody(model: ModelConfig, options: ProviderOptions, request: ChatRequest): JsonObject {
            val caps = model.capabilities
            val adaptive = caps.reasoning && caps.reasoningEfforts.isNotEmpty()
            val effort = request.reasoningEffort
            var thinkingOn = false
            return buildJsonObject {
                put("model", request.modelId)
                put("max_tokens", request.maxOutputTokens)
                val cache = request.cache
                val system = request.system?.takeIf { it.isNotBlank() }
                if (system != null) {
                    if (cache != null) put("system", AnthropicCache.system(system, cache)) else put("system", system)
                }
                val turns = turns(request).let { if (cache != null) AnthropicCache.mark(it, cache) else it }
                put("messages", JsonArray(AnthropicChanges.messages(turns, request.start) { it.toJson() }))
                if (adaptive) {
                    val chosenEffort: ReasoningEffort?
                    if (effort == ReasoningEffort.NONE && caps.canDisableReasoning) {
                        putJsonObject("thinking") { put("type", "disabled") }
                        chosenEffort = null
                    } else {
                        thinkingOn = true
                        putJsonObject("thinking") {
                            put("type", "adaptive")
                            if (!NO_DISPLAY_MODELS.containsMatchIn(request.modelId)) {
                                put("display", if (request.includeThinking) "summarized" else "omitted")
                            }
                        }
                        chosenEffort =
                            if (effort == ReasoningEffort.NONE) {
                                caps.reasoningEfforts.filter { it != ReasoningEffort.NONE }.minOrNull()
                            } else {
                                effort
                            }
                    }
                    if (chosenEffort != null && chosenEffort != ReasoningEffort.NONE &&
                        chosenEffort in caps.reasoningEfforts
                    ) {
                        putJsonObject("output_config") { put("effort", chosenEffort.value) }
                    }
                }
                val temperature = request.temperature
                if (temperature != null && caps.temperature && !thinkingOn &&
                    allowsSampling(options.anthropicVersion)
                ) {
                    put("temperature", temperature)
                }
                if (request.stop.isNotEmpty()) {
                    putJsonArray("stop_sequences") {
                        request.stop.forEach { add(JsonPrimitive(it)) }
                    }
                }
                val webSearch = request.webSearch
                if (request.tools.isNotEmpty() || webSearch != null) {
                    val tools = buildList {
                        for (t in request.tools) {
                            add(
                                buildJsonObject {
                                    put("name", t.name)
                                    put("description", t.description)
                                    put(
                                        "input_schema",
                                        parseJsonOrNull(t.parametersJson)
                                            ?: JsonObject(mapOf("type" to JsonPrimitive("object")))
                                    )
                                }
                            )
                        }
                        // The server tool comes last, so the function tools keep their place (PLAN §9.3.9).
                        if (webSearch != null) {
                            add(
                                buildJsonObject {
                                    put("type", WebSearchSupport.TYPE)
                                    put("name", WebSearchSupport.TOOL_NAME)
                                    put("max_uses", webSearch.maxUses)
                                    webSearch.timezone?.let { zone ->
                                        putJsonObject("user_location") {
                                            put("type", "approximate")
                                            put("timezone", zone)
                                        }
                                    }
                                }
                            )
                        }
                    }
                    // Without a system prompt, M1 goes on the last tool (PLAN §9.4.5).
                    val marked = if (cache != null && system == null) AnthropicCache.lastTool(tools, cache) else tools
                    put("tools", JsonArray(marked))
                }
                put("stream", true)
            }
        }

        /**
         * Messages with the replay rule applied; consecutive same-role turns are merged. Thinking is replayed only for
         * the current turn (after the last user message): models with preserved thinking check every replayed block
         * against all that came before it, which fails once the prompt changed or a block in between is missing.
         * Leaving out all older thinking is allowed (PLAN §9.3.10).
         */
        private fun turns(request: ChatRequest): List<AnthropicCache.Turn> {
            val flattenedCalls = HashSet<String>()
            val turns = ArrayList<AnthropicCache.Turn>()
            val currentTurn = request.messages.indexOfLast { it.role == LlmRole.USER } + 1
            for ((index, message) in request.messages.withIndex()) {
                val role = if (message.role == LlmRole.ASSISTANT) "assistant" else "user"
                val blocks = ArrayList<JsonObject>()
                for (part in message.parts) {
                    when (part) {
                        is LlmPart.Text -> {
                            val raw = part.replay?.takeIf {
                                request.serverBlocksMatch(it)
                            }?.let { parseJsonOrNull(it.json).obj() }
                            if (raw !=
                                null
                            ) {
                                blocks += raw
                            } else if (part.text.isNotEmpty()) {
                                blocks += textBlock(part.text)
                            }
                        }

                        // Raw only for the same model with the tool offered; any other request gets the text.
                        is LlmPart.ServerToolCall -> {
                            val raw = part.replay?.takeIf {
                                request.serverBlocksMatch(it)
                            }?.let { parseJsonOrNull(it.json).obj() }
                            blocks += raw ?: textBlock(part.flat)
                        }

                        is LlmPart.ServerToolResult -> {
                            val raw = part.replay?.takeIf {
                                request.serverBlocksMatch(it)
                            }?.let { parseJsonOrNull(it.json).obj() }
                            blocks += raw ?: textBlock(part.flat)
                        }

                        is LlmPart.Image ->
                            blocks +=
                                buildJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", part.mimeType)
                                        put("data", part.base64)
                                    }
                                }

                        is LlmPart.Thinking -> {
                            val replay = part.replay
                            if (request.replayThinking && index >= currentTurn && replay != null &&
                                replay.matches(ApiFormat.ANTHROPIC_MESSAGES, request.modelId)
                            ) {
                                parseJsonOrNull(replay.json).obj()?.let { blocks += it }
                            }
                        }

                        is LlmPart.ToolCall -> {
                            val replay = part.replay
                            if (replay != null && replay.matches(ApiFormat.ANTHROPIC_MESSAGES, request.modelId)) {
                                blocks +=
                                    buildJsonObject {
                                        put("type", "tool_use")
                                        put("id", part.id)
                                        put("name", part.name)
                                        put(
                                            "input",
                                            parseJsonOrNull(part.argumentsJson).obj() ?: JsonObject(emptyMap())
                                        )
                                    }
                            } else {
                                flattenedCalls += part.id
                                blocks += textBlock("[Called tool ${part.name} with ${part.argumentsJson}]")
                            }
                        }

                        is LlmPart.ToolResult ->
                            blocks +=
                                if (part.callId in flattenedCalls) {
                                    textBlock("[Tool ${if (part.isError) "error" else "result"}: ${part.content}]")
                                } else {
                                    buildJsonObject {
                                        put("type", "tool_result")
                                        put("tool_use_id", part.callId)
                                        put("content", part.content)
                                        if (part.isError) put("is_error", true)
                                    }
                                }
                    }
                }
                if (blocks.isEmpty()) continue
                val last = turns.lastOrNull()
                if (last != null && last.role == role) {
                    turns[turns.lastIndex] =
                        last.copy(blocks = last.blocks + blocks, settings = message.settings ?: last.settings)
                } else {
                    turns += AnthropicCache.Turn(role, blocks, message.settings)
                }
            }
            return turns
        }

        private fun AnthropicCache.Turn.toJson() = buildJsonObject {
            put("role", role)
            put("content", JsonArray(blocks))
        }

        /**
         * Web search blocks and cited text go back raw only to the same model, with the tool offered: whether the API
         * takes them otherwise is not documented (VERIFY), so plain text is the fallback (PLAN §9.3.9).
         */
        private fun ChatRequest.serverBlocksMatch(replay: ProviderReplay) =
            webSearch != null && replay.matches(ApiFormat.ANTHROPIC_MESSAGES, modelId)

        private fun textBlock(text: String) = buildJsonObject {
            put("type", "text")
            put("text", text)
        }

        internal fun parseModel(m: JsonObject, version: String): RemoteModel? {
            val id = m.str("id") ?: return null
            val caps = m.obj("capabilities")
            val capabilities =
                caps?.let { c ->
                    val efforts =
                        ReasoningEffort.COMMON
                            .filter { it != ReasoningEffort.NONE && it != ReasoningEffort.AUTO }
                            .filter { c.supported("effort", it.value) == true }
                    val thinking = c.supported("thinking") ?: false
                    ModelCapabilities(
                        vision = c.supported("image_input") ?: false,
                        pdf = c.supported("pdf_input") ?: false,
                        tools = true,
                        reasoning = thinking,
                        reasoningEfforts = efforts,
                        canDisableReasoning = c.supported("thinking", "types", "disabled") ?: !thinking,
                        temperature = allowsSampling(version),
                        structuredOutput = c.supported("structured_outputs") ?: false
                    )
                }
            val lifecycle = m["lifecycle"]?.toString()?.lowercase().orEmpty()
            return RemoteModel(
                id = id,
                displayName = m.str("display_name"),
                contextWindow = m.int("max_input_tokens"),
                maxOutput = m.int("max_tokens"),
                capabilities = capabilities,
                pricing = null,
                deprecated = "deprecat" in lifecycle || "retir" in lifecycle
            )
        }

        internal fun stopReason(value: String?): StopReason = when (value) {
            null -> StopReason.UNKNOWN
            "end_turn" -> StopReason.END_TURN
            "max_tokens", "model_context_window_exceeded" -> StopReason.MAX_TOKENS
            "tool_use" -> StopReason.TOOL_USE
            "stop_sequence" -> StopReason.STOP_SEQUENCE
            "refusal" -> StopReason.REFUSAL
            "pause_turn" -> StopReason.PAUSED
            else -> StopReason.UNKNOWN
        }
    }

    /** Per-response streaming state machine (PLAN §4.3 A stream mapping table). */
    internal class StreamState(private val modelId: String) {
        private class Block(val type: String, val id: String? = null, val name: String? = null) {
            val text = StringBuilder()
            var signature: String? = null

            /** A server tool call's start block, sent back with its input filled in. */
            var start: JsonObject? = null

            /** Web search citations on a text block, as received. */
            val citations = ArrayList<JsonElement>()
        }

        private val blocks = HashMap<Int, Block>()
        private var usage = TokenUsage()
        private var stopReason: String? = null
        var finished = false
            private set

        fun onEvent(type: String?, data: JsonObject): List<StreamEvent> = when (type) {
            "message_start" -> {
                val message = data.obj("message")
                val out = mutableListOf<StreamEvent>(StreamEvent.Started(message?.str("id"), message?.str("model")))
                message?.obj("usage")?.let { out += updateUsage(it) }
                out
            }

            "content_block_start" -> blockStart(data.int("index") ?: 0, data.obj("content_block"))

            "content_block_delta" -> blockDelta(data.int("index") ?: 0, data.obj("delta"))

            "content_block_stop" -> blockStop(data.int("index") ?: 0)

            "message_delta" -> {
                data.obj("delta")?.str("stop_reason")?.let { stopReason = it }
                data.obj("usage")?.let { listOf(updateUsage(it)) } ?: emptyList()
            }

            "message_stop" -> {
                finished = true
                listOf(StreamEvent.Completed(stopReason(stopReason), usage))
            }

            "error" -> throw ErrorMapper.fromStreamError(data.obj("error") ?: data)

            else -> emptyList() // ping and unknown future events
        }

        private fun blockStart(index: Int, block: JsonObject?): List<StreamEvent> {
            block ?: return emptyList()
            return when (val type = block.str("type")) {
                "text" -> {
                    val b = Block("text")
                    blocks[index] = b
                    // VERIFY: citations may also arrive on the block's start (PLAN §9.3.9).
                    (block["citations"] as? JsonArray)?.let { b.citations.addAll(it) }
                    block.str("text")?.takeIf { it.isNotEmpty() }?.let {
                        b.text.append(it)
                        listOf(StreamEvent.TextDelta(it))
                    } ?: emptyList()
                }

                "server_tool_use" -> {
                    val id = block.str("id").orEmpty()
                    val name = block.str("name").orEmpty()
                    blocks[index] = Block("server_tool_use", id, name).also { it.start = block }
                    listOf(StreamEvent.ServerToolStart(index, id, name))
                }

                "thinking" -> {
                    blocks[index] = Block("thinking")
                    block.str("thinking")?.takeIf { it.isNotEmpty() }?.let {
                        blocks.getValue(index).text.append(it)
                        listOf(StreamEvent.ThinkingDelta(it))
                    } ?: emptyList()
                }

                "redacted_thinking" ->
                    listOf(
                        StreamEvent.ThinkingComplete(
                            null,
                            ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, block.toString())
                        )
                    )

                "tool_use" -> {
                    val id = block.str("id").orEmpty()
                    val name = block.str("name").orEmpty()
                    blocks[index] = Block("tool_use", id, name)
                    listOf(StreamEvent.ToolCallStart(index, id, name))
                }

                else -> {
                    if (type != null) blocks[index] = Block(type)
                    // A server tool's result arrives whole (in practice web_search_tool_result).
                    val toolUseId = block.str("tool_use_id")
                    if (type != null && type.endsWith("_tool_result") && toolUseId != null) {
                        listOf(
                            StreamEvent.ServerToolResult(
                                toolUseId,
                                type.removeSuffix("_tool_result"),
                                searchResult(block["content"]),
                                ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, block.toString())
                            )
                        )
                    } else {
                        emptyList()
                    }
                }
            }
        }

        private fun searchResult(content: JsonElement?): WebSearchResult = when (content) {
            is JsonArray ->
                WebSearchResult(
                    sources =
                        content.mapNotNull { it as? JsonObject }.filter { it.str("type") == "web_search_result" }.map {
                            WebSource(it.str("url").orEmpty(), it.str("title").orEmpty(), it.str("page_age"))
                        }
                )

            is JsonObject -> WebSearchResult(errorCode = content.str("error_code") ?: "unknown")

            else -> WebSearchResult()
        }

        private fun blockDelta(index: Int, delta: JsonObject?): List<StreamEvent> {
            delta ?: return emptyList()
            val block = blocks[index]
            return when (delta.str("type")) {
                "text_delta" ->
                    delta.str("text")?.let {
                        block?.text?.append(it)
                        listOf(StreamEvent.TextDelta(it))
                    } ?: emptyList()

                "citations_delta" -> {
                    delta["citation"]?.let { block?.citations?.add(it) }
                    emptyList()
                }

                "thinking_delta" ->
                    delta.str("thinking")?.let {
                        block?.text?.append(it)
                        listOf(StreamEvent.ThinkingDelta(it))
                    } ?: emptyList()

                "signature_delta" -> {
                    if (block != null) block.signature = (block.signature ?: "") + delta.str("signature").orEmpty()
                    emptyList()
                }

                "input_json_delta" ->
                    delta.str("partial_json")?.takeIf { it.isNotEmpty() }?.let {
                        block?.text?.append(it)
                        // A server tool's input is not a client call: it is reported once complete.
                        if (block?.type ==
                            "server_tool_use"
                        ) {
                            emptyList()
                        } else {
                            listOf(StreamEvent.ToolCallDelta(index, it))
                        }
                    } ?: emptyList()

                else -> emptyList()
            }
        }

        private fun blockStop(index: Int): List<StreamEvent> {
            val block = blocks.remove(index) ?: return emptyList()
            return when (block.type) {
                "thinking" -> {
                    val raw =
                        buildJsonObject {
                            put("type", "thinking")
                            put("thinking", block.text.toString())
                            block.signature?.let { put("signature", it) }
                        }
                    listOf(
                        StreamEvent.ThinkingComplete(
                            block.signature,
                            ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, raw.toString())
                        )
                    )
                }

                "text" -> {
                    if (block.citations.isEmpty()) {
                        listOf(StreamEvent.TextBlockEnd(emptyList(), null))
                    } else {
                        val raw =
                            buildJsonObject {
                                put("type", "text")
                                put("text", block.text.toString())
                                put("citations", JsonArray(block.citations))
                            }
                        listOf(
                            StreamEvent.TextBlockEnd(
                                block.citations.mapNotNull { citation(it) },
                                ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, raw.toString())
                            )
                        )
                    }
                }

                "server_tool_use" -> {
                    val input = block.text.toString().ifBlank { "{}" }
                    val raw =
                        JsonObject(
                            (block.start ?: JsonObject(emptyMap())).toMutableMap().apply {
                                put("input", parseJsonOrNull(input) ?: JsonObject(emptyMap()))
                            }
                        )
                    listOf(
                        StreamEvent.ServerToolCall(
                            index,
                            block.id.orEmpty(),
                            block.name.orEmpty(),
                            input,
                            ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, raw.toString())
                        )
                    )
                }

                "tool_use" -> {
                    val args = block.text.toString().ifBlank { "{}" }
                    val raw =
                        buildJsonObject {
                            put("type", "tool_use")
                            put("id", block.id.orEmpty())
                            put("name", block.name.orEmpty())
                            put("input", parseJsonOrNull(args) ?: JsonObject(emptyMap()))
                        }
                    listOf(
                        StreamEvent.ToolCallComplete(
                            index,
                            block.id.orEmpty(),
                            block.name.orEmpty(),
                            args,
                            ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, raw.toString())
                        )
                    )
                }

                else -> emptyList()
            }
        }

        private fun citation(element: JsonElement): Citation? {
            val c = element as? JsonObject ?: return null
            val url = c.str("url") ?: return null
            return Citation(url, c.str("title").orEmpty(), c.str("cited_text").orEmpty())
        }

        /** Anthropic usage is cumulative; `input_tokens` excludes cache reads/writes, so the total is rebuilt. */
        private fun updateUsage(u: JsonObject): StreamEvent {
            val uncached = u.int("input_tokens")
            val cacheRead = u.int("cache_read_input_tokens")
            val cacheWrite = u.int("cache_creation_input_tokens")
            val partial =
                TokenUsage(
                    outputTokens = u.int("output_tokens"),
                    cacheReadTokens = cacheRead,
                    cacheWriteTokens = cacheWrite,
                    webSearchRequests = u.obj("server_tool_use")?.int("web_search_requests"),
                    cacheWrite1hTokens = u.obj("cache_creation")?.int("ephemeral_1h_input_tokens")
                )
            var merged = usage.mergedWith(partial)
            if (uncached != null) {
                merged =
                    merged.copy(inputTokens = uncached + (merged.cacheReadTokens ?: 0) + (merged.cacheWriteTokens ?: 0))
            }
            usage = merged
            return StreamEvent.UsageUpdate(usage)
        }
    }
}
