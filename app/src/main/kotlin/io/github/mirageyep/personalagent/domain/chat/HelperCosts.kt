package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import javax.inject.Inject

/** The helper model by name, and what some work costs with it; null when its price is not known. */
data class HelperCost(val model: String, val cost: Double?)

/** Tells before something is turned on or tapped which helper model does it, and for how much. */
class HelperCosts
@Inject
constructor(private val resolver: TargetResolver, private val utility: UtilityModel) {
    /** Null while no model can answer. */
    suspend fun of(input: Int, output: Int): HelperCost? = try {
        val model = utility.targetFor(resolver.defaultTarget().target).model
        val usage = TokenUsage(inputTokens = input, outputTokens = output)
        HelperCost(model.displayName, CostCalculator.cost(usage, model.pricing))
    } catch (e: LlmError) {
        null
    }
}
