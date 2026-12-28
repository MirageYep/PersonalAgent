package io.github.mirageyep.personalagent.data.llm

import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/** What the formats have in common when they turn texts into vectors (PLAN §9.5.4). */
internal object EmbeddingWire {
    /** gemini-embedding-2 has no field for the task; it is written into the text, whoever serves the model. */
    fun texts(request: EmbeddingRequest): List<String> = when {
        "gemini-embedding-2" !in request.modelId -> request.texts
        request.question -> request.texts.map { "task: search result | query: $it" }
        else -> request.texts.map { "title: none | text: $it" }
    }

    /** The numbers with length 1. Shortened vectors do not have it by themselves. */
    fun vector(numbers: JsonArray?): FloatArray {
        val raw = numbers?.map { (it as? JsonPrimitive)?.floatOrNull ?: throw unreadable() }.orEmpty()
        val length = sqrt(raw.sumOf { it.toDouble() * it })
        if (length == 0.0 || !length.isFinite()) throw unreadable()
        return FloatArray(raw.size) { (raw[it] / length).toFloat() }
    }

    fun unreadable() = LlmError.Parse("The answer holds no embeddings")
}
