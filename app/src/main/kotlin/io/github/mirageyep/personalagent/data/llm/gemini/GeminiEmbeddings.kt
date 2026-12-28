package io.github.mirageyep.personalagent.data.llm.gemini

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
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** `POST {base}/models/{id}:batchEmbedContents`. Every text has an entry, or they would become one vector. */
internal object GeminiEmbeddings {
    suspend fun embed(client: HttpClient, provider: ResolvedProvider, request: EmbeddingRequest): EmbeddingResult {
        val url = UrlPolicy.join(provider.provider.baseUrl, "models/${id(request)}:batchEmbedContents")
        val result = parse(HttpSupport.postJson(client, url, provider, buildBody(request)))
        if (result.vectors.size != request.texts.size) throw EmbeddingWire.unreadable()
        return result
    }

    private fun id(request: EmbeddingRequest) = request.modelId.removePrefix("models/")

    fun buildBody(request: EmbeddingRequest): JsonObject = buildJsonObject {
        putJsonArray("requests") {
            for (text in EmbeddingWire.texts(request)) {
                addJsonObject {
                    put("model", "models/${id(request)}")
                    putJsonObject("content") { putJsonArray("parts") { addJsonObject { put("text", text) } } }
                    if ("gemini-embedding-001" in request.modelId) {
                        put("taskType", if (request.question) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT")
                    }
                    request.dimensions?.let { put("output_dimensionality", it) }
                }
            }
        }
    }

    fun parse(text: String): EmbeddingResult {
        val root = parseJsonOrNull(text).obj() ?: throw EmbeddingWire.unreadable()
        val items = root.arr("embeddings")?.mapNotNull { it.obj() } ?: throw EmbeddingWire.unreadable()
        return EmbeddingResult(
            items.map { EmbeddingWire.vector(it.arr("values")) },
            // Google's page does not show token counts for this call, so they may be missing (VERIFY).
            root["usageMetadata"].obj()?.int("promptTokenCount")
        )
    }
}
