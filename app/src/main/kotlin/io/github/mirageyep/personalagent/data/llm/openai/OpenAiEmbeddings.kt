package io.github.mirageyep.personalagent.data.llm.openai

import io.github.mirageyep.personalagent.data.llm.EmbeddingWire
import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.int
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** `POST {base}/embeddings`: OpenAI, OpenRouter, Ollama, LM Studio and Google's compatible address. */
internal object OpenAiEmbeddings {
    suspend fun embed(client: HttpClient, provider: ResolvedProvider, request: EmbeddingRequest): EmbeddingResult {
        val url = UrlPolicy.join(provider.provider.baseUrl, "embeddings")
        suspend fun ask(r: EmbeddingRequest) = parse(HttpSupport.postJson(client, url, provider, buildBody(r)))
        val all = ask(request)
        if (all.vectors.size == request.texts.size) return all
        // A server that makes one vector of a whole list gets the texts one at a time.
        if (request.texts.size == 1) throw EmbeddingWire.unreadable()
        val single =
            request.texts.map { text ->
                ask(request.copy(texts = listOf(text))).also {
                    if (it.vectors.size !=
                        1
                    ) {
                        throw EmbeddingWire.unreadable()
                    }
                }
            }
        val tokens = (single + all).map { it.inputTokens }
        return EmbeddingResult(single.map { it.vectors.single() }, if (null in tokens) null else tokens.sumOf { it!! })
    }

    fun buildBody(request: EmbeddingRequest): JsonObject = buildJsonObject {
        put("model", request.modelId)
        putJsonArray("input") { EmbeddingWire.texts(request).forEach { add(it) } }
        request.dimensions?.let { put("dimensions", it) }
    }

    fun parse(text: String): EmbeddingResult {
        val root = parseJsonOrNull(text).obj() ?: throw EmbeddingWire.unreadable()
        val items = root.arr("data")?.mapNotNull { it.obj() } ?: throw EmbeddingWire.unreadable()
        val sorted = if (items.all { it.int("index") != null }) items.sortedBy { it.int("index") } else items
        return EmbeddingResult(
            sorted.map { EmbeddingWire.vector(it.arr("embedding")) },
            root["usage"].obj()?.int("prompt_tokens")
        )
    }
}
