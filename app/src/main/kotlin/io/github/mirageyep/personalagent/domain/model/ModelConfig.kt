package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ModelCapabilities(
    val vision: Boolean = false,
    val pdf: Boolean = false,
    val tools: Boolean = false,
    val reasoning: Boolean = false,
    /**
     * The levels offered for this model, lowest first. [ReasoningEffort.NONE] is listed only when the user chose to
     * offer it; [canDisableReasoning] says whether the API accepts it.
     */
    val reasoningEfforts: List<ReasoningEffort> = emptyList(),
    val canDisableReasoning: Boolean = true,
    /** Whether `temperature` may be sent. */
    val temperature: Boolean = true,
    val structuredOutput: Boolean = false
) {
    /** The levels to choose from: none while reasoning is off, although the model keeps its list. */
    val offeredEfforts: List<ReasoningEffort> get() = if (reasoning) reasoningEfforts else emptyList()

    /** Whether a request to this model may carry [effort]. */
    fun accepts(effort: ReasoningEffort): Boolean = reasoning &&
        (effort in reasoningEfforts || (effort == ReasoningEffort.NONE && canDisableReasoning))
}

/** USD per one million tokens. Null means unknown. */
@Serializable
data class ModelPricing(
    val inputPerMTok: Double? = null,
    val outputPerMTok: Double? = null,
    val cacheReadPerMTok: Double? = null,
    val cacheWritePerMTok: Double? = null,
    val longPrompt: LongPromptPrice? = null
)

/**
 * With more than [aboveTokens] input tokens, cached ones included, the whole request costs these multiples of the
 * model's prices. Cache prices follow the input price (PLAN §9.4.22).
 */
@Serializable
data class LongPromptPrice(val aboveTokens: Int, val inputFactor: Double, val outputFactor: Double)

@Serializable
data class GenerationDefaults(
    val maxOutputTokens: Int? = null,
    val temperature: Double? = null,
    val reasoningEffort: ReasoningEffort? = null,
    val showThinking: Boolean = true
)

enum class ModelSource { FETCHED, MANUAL, PRESET, IMPORTED }

/** A model enabled under a provider. [id] is the local row id ("model ref"); [modelId] is the provider's id. */
@Serializable
data class ModelConfig(
    val id: String,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val capabilities: ModelCapabilities,
    val contextWindow: Int?,
    val maxOutputTokens: Int?,
    val pricing: ModelPricing?,
    val defaults: GenerationDefaults,
    val favorite: Boolean,
    val enabled: Boolean,
    val source: ModelSource,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** When [pricing] was saved from models.dev; null for any other price. */
    val pricingUpdatedAt: Long? = null
) {
    /** The same model with these thinking levels, and with [default] if it is one of them. */
    fun withThinking(on: Boolean, levels: List<ReasoningEffort>, default: ReasoningEffort?): ModelConfig = copy(
        capabilities =
            capabilities.copy(
                reasoning = on,
                reasoningEfforts = levels,
                // Offering "none" means the API takes it; leaving it out only hides it.
                canDisableReasoning = capabilities.canDisableReasoning || ReasoningEffort.NONE in levels
            ),
        defaults = defaults.copy(reasoningEffort = default?.takeIf { it in levels })
    )
}
