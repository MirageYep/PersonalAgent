package io.github.mirageyep.personalagent.data.llm.openai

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
import io.github.mirageyep.personalagent.domain.llm.Citation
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
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.llm.WebSource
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
 * OpenAI Responses (PLAN §4.3 C, §9.4.20), stateless: `store: false`, every request carries the whole window, and
 * every output item is kept as received for replay (see [ResponsesInput]). The system prompt is the first
 * `developer` message, not `instructions`, which GPT-6.2 and later bill uncached on every request.
 */
class OpenAiResponsesAdapter(private val client: HttpClient) : ChatAdapter {
    override val format = ApiFormat.OPENAI_RESPONSES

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
                for (event in state.onEvent(data.str("type") ?: sse.event, data)) emit(event)
                state.failure?.let { throw it }
            }
            if (!state.finished) throw LlmError.Network(NetKind.INTERRUPTED)
        }
    }

    override suspend fun embed(provider: ResolvedProvider, request: EmbeddingRequest): EmbeddingResult =
        OpenAiEmbeddings.embed(client, provider, request)

    override suspend fun listModels(provider: ResolvedProvider): List<RemoteModel> = listOpenAiModels(client, provider)

    companion object {
        const val PATH = "responses"

        /** The API's smallest `max_output_tokens`. */
        const val MIN_OUTPUT_TOKENS = 16

        fun buildBody(model: ModelConfig, request: ChatRequest): JsonObject {
            val caps = model.capabilities
            val effort = ResponsesInput.levelAtTop(request) ?: request.reasoningEffort
            val offOk = effort == ReasoningEffort.NONE && caps.canDisableReasoning
            val effortAllowed = caps.reasoning && effort != null && (effort in caps.reasoningEfforts || offOk)
            val reasoningOff = effortAllowed && effort == ReasoningEffort.NONE
            val webSearch = request.webSearch
            return buildJsonObject {
                put("model", request.modelId)
                putJsonArray("input") {
                    request.system?.takeIf { it.isNotBlank() }?.let { system ->
                        add(
                            buildJsonObject {
                                put("role", "developer")
                                put("content", system)
                            }
                        )
                    }
                    ResponsesInput.items(request).forEach { add(it) }
                }
                put("max_output_tokens", maxOf(MIN_OUTPUT_TOKENS, request.maxOutputTokens))
                if (caps.reasoning) {
                    val reasoning =
                        buildJsonObject {
                            if (effortAllowed) put("effort", effort.value)
                            if (request.includeThinking && !reasoningOff) put("summary", "auto")
                        }
                    if (reasoning.isNotEmpty()) put("reasoning", reasoning)
                }
                val include =
                    buildList {
                        if (request.replayThinking && caps.reasoning && !reasoningOff) {
                            add("reasoning.encrypted_content")
                        }
                        if (webSearch != null) add("web_search_call.action.sources")
                    }
                if (include.isNotEmpty()) putJsonArray("include") { include.forEach { add(JsonPrimitive(it)) } }
                val temperature = request.temperature
                if (temperature != null && caps.temperature && (!caps.reasoning || reasoningOff)) {
                    put("temperature", temperature)
                }
                if (request.tools.isNotEmpty() || webSearch != null) {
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
                                    // Left out, the API tries to make the schema strict (PLAN §9.4.20).
                                    put("strict", false)
                                }
                            )
                        }
                        // The server tool comes last, so the function tools keep their place.
                        if (webSearch != null) {
                            add(
                                buildJsonObject {
                                    put("type", WebSearchSupport.TOOL_NAME)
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
                }
                if (webSearch != null) put("max_tool_calls", webSearch.maxUses)
                put("store", false)
                put("stream", true)
            }
        }
    }

    /** One response's events (PLAN §9.4.20 stream mapping). */
    internal class StreamState(private val modelId: String) {
        private var started = false
        private var sawFunctionCall = false
        private var sawRefusal = false
        private var searches = 0
        private var usage: TokenUsage? = null

        /** Output indexes whose text or summary arrived as deltas. */
        private val streamed = HashSet<Int>()

        var finished = false
            private set

        /** Set by `response.failed`, thrown after the events before it are emitted. */
        var failure: LlmError? = null
            private set

        fun onEvent(type: String?, data: JsonObject): List<StreamEvent> {
            val out = ArrayList<StreamEvent>()
            if (!started) {
                started = true
                val response = data.obj("response")
                out += StreamEvent.Started(response?.str("id"), response?.str("model"))
            }
            val index = data.int("output_index") ?: 0
            when (type) {
                "response.output_item.added" -> itemAdded(index, data.obj("item"), out)

                "response.output_item.done" -> data.obj("item")?.let { itemDone(index, it, out) }

                "response.reasoning_summary_part.added" ->
                    if ((data.int("summary_index") ?: 0) > 0 && index in streamed) {
                        out += StreamEvent.ThinkingDelta("\n\n")
                    }

                "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                    data.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                        streamed += index
                        out += StreamEvent.ThinkingDelta(it)
                    }

                "response.output_text.delta" -> data.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                    streamed += index
                    out += StreamEvent.TextDelta(it)
                }

                "response.refusal.delta" -> data.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                    streamed += index
                    sawRefusal = true
                    out += StreamEvent.TextDelta(it)
                }

                "response.function_call_arguments.delta" -> data.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                    out += StreamEvent.ToolCallDelta(index, it)
                }

                "response.completed" -> {
                    finished = true
                    data.obj("response")?.obj("usage")?.let { out += updateUsage(it) }
                    val reason =
                        when {
                            sawFunctionCall -> StopReason.TOOL_USE
                            sawRefusal -> StopReason.REFUSAL
                            else -> StopReason.END_TURN
                        }
                    out += StreamEvent.Completed(reason, usage)
                }

                "response.incomplete" -> {
                    finished = true
                    val response = data.obj("response")
                    response?.obj("usage")?.let { out += updateUsage(it) }
                    val reason =
                        when (response?.obj("incomplete_details")?.str("reason")) {
                            "max_output_tokens" -> StopReason.MAX_TOKENS
                            "content_filter" -> StopReason.CONTENT_FILTER
                            else -> StopReason.UNKNOWN
                        }
                    out += StreamEvent.Completed(reason, usage)
                }

                "response.failed" -> {
                    finished = true
                    val response = data.obj("response")
                    response?.obj("usage")?.let { out += updateUsage(it) }
                    failure =
                        ErrorMapper.fromStreamError(
                            response?.obj("error") ?: JsonObject(mapOf("code" to JsonPrimitive("server_error")))
                        )
                }

                "error" -> throw ErrorMapper.fromStreamError(JsonObject(data - "type" - "sequence_number"))

                else -> Unit // lifecycle, content parts, annotations, search progress and future events
            }
            return out
        }

        private fun itemAdded(index: Int, item: JsonObject?, out: MutableList<StreamEvent>) {
            item ?: return
            when (item.str("type")) {
                "function_call" ->
                    out += StreamEvent.ToolCallStart(index, item.str("call_id").orEmpty(), item.str("name").orEmpty())

                "web_search_call" -> out += StreamEvent.ServerToolStart(index, item.str("id").orEmpty(), SEARCH)
            }
        }

        private fun itemDone(index: Int, item: JsonObject, out: MutableList<StreamEvent>) {
            val replay = ProviderReplay(ApiFormat.OPENAI_RESPONSES, modelId, item.toString())
            when (item.str("type")) {
                "reasoning" -> {
                    if (index !in streamed) {
                        val summary =
                            item.arr("summary").orEmpty().mapNotNull { it.obj()?.str("text") }.filter {
                                it.isNotEmpty()
                            }
                        if (summary.isNotEmpty()) out += StreamEvent.ThinkingDelta(summary.joinToString("\n\n"))
                    }
                    out += StreamEvent.ThinkingComplete(null, replay)
                }

                "message" -> {
                    val content = item.arr("content").orEmpty().mapNotNull { it.obj() }
                    if (index !in streamed) {
                        val text =
                            content.joinToString("") { it.str("text") ?: it.str("refusal").orEmpty() }
                        if (content.any { it.str("type") == "refusal" }) sawRefusal = true
                        if (text.isNotEmpty()) out += StreamEvent.TextDelta(text)
                    }
                    out += StreamEvent.TextBlockEnd(citations(content), replay)
                }

                "function_call" -> {
                    sawFunctionCall = true
                    out +=
                        StreamEvent.ToolCallComplete(
                            index,
                            item.str("call_id").orEmpty(),
                            item.str("name").orEmpty(),
                            item.str("arguments")?.ifBlank { null } ?: "{}",
                            replay
                        )
                }

                "web_search_call" -> {
                    val id = item.str("id").orEmpty()
                    val action = item.obj("action")
                    val failed = item.str("status") == "failed"
                    val actionType = action?.str("type")
                    if (!failed && (actionType == null || actionType == "search")) searches++
                    out += StreamEvent.ServerToolCall(index, id, SEARCH, searchInput(action).toString(), replay)
                    out += StreamEvent.ServerToolResult(id, SEARCH, searchResult(action, failed), null)
                }
            }
        }

        /** `url_citation` annotations of the message's text parts, one per address. */
        private fun citations(content: List<JsonObject>): List<Citation> = content
            .flatMap { it.arr("annotations").orEmpty() }
            .mapNotNull { it.obj() }
            .filter { it.str("type") == "url_citation" && it.str("url") != null }
            .distinctBy { it.str("url") }
            .map { Citation(it.str("url")!!, it.str("title").orEmpty()) }

        private fun searchInput(action: JsonObject?): JsonObject = buildJsonObject {
            val url = action?.str("url")
            val query = action?.str("query") ?: action?.arr("queries")?.firstOrNull()?.let {
                (it as? JsonPrimitive)?.content
            }
            when {
                query != null -> put("query", query)
                url != null -> put("url", url)
                else -> put("query", "")
            }
        }

        private fun searchResult(action: JsonObject?, failed: Boolean): WebSearchResult {
            if (failed) return WebSearchResult(errorCode = "failed")
            val sources =
                action?.arr("sources").orEmpty().mapNotNull { it.obj()?.str("url") }.ifEmpty {
                    listOfNotNull(action?.str("url"))
                }
            return WebSearchResult(sources.distinct().map { WebSource(it, "") })
        }

        /** Responses usage is reported once, whole; `input_tokens` already counts cached and written tokens. */
        private fun updateUsage(u: JsonObject): StreamEvent {
            val input = u.obj("input_tokens_details")
            val next =
                TokenUsage(
                    inputTokens = u.int("input_tokens"),
                    outputTokens = u.int("output_tokens"),
                    cacheReadTokens = input?.int("cached_tokens"),
                    cacheWriteTokens = input?.int("cache_write_tokens"),
                    reasoningTokens = u.obj("output_tokens_details")?.int("reasoning_tokens"),
                    webSearchRequests = searches.takeIf { it > 0 },
                    cacheWrite1hTokens = input?.obj("cache_write_tokens_details")?.int("ttl_12h_tokens")
                )
            usage = usage?.mergedWith(next) ?: next
            return StreamEvent.UsageUpdate(usage!!)
        }

        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()

        companion object {
            private const val SEARCH = WebSearchSupport.TOOL_NAME
        }
    }
}
