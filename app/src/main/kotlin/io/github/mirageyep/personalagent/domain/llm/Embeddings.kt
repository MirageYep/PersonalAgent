package io.github.mirageyep.personalagent.domain.llm

/**
 * Texts whose meaning is asked for as numbers (PLAN §9.5.4). [question]: they look for something, instead of being
 * what is looked for; some models want to know. [dimensions]: how many numbers, for models that can shorten.
 */
data class EmbeddingRequest(
    val modelId: String,
    val texts: List<String>,
    val question: Boolean,
    val dimensions: Int? = null
)

/** One vector of length 1 for each text, in their order. */
data class EmbeddingResult(val vectors: List<FloatArray>, val inputTokens: Int?)
