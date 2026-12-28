package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider

/**
 * What a run of a task roughly costs in US dollars, and at most in a month (PLAN §9.5.2). The sizes below are guesses:
 * what a run really costs depends on what the model reads and writes.
 */
data class TaskCost(val from: Double, val to: Double, val month: Double) {
    companion object {
        private val SMALL = TokenUsage(inputTokens = 3_000, outputTokens = 500)
        private const val INPUT = 8_000
        private const val INPUT_WITH_WEEK = INPUT + WeekDigest.MAX_TOKENS
        private const val INPUT_WITH_WEB = 30_000
        private const val OUTPUT = 2_000
        private const val SEARCHES = 3

        /** Null when the price of the [model] is not known. [searches] is the most a reply may make, 0 for none. */
        fun of(
            provider: Provider,
            model: ModelConfig,
            recurrence: Recurrence,
            withWeek: Boolean,
            web: Boolean,
            searches: Int
        ): TaskCost? {
            val large =
                TokenUsage(
                    inputTokens =
                        when {
                            withWeek -> INPUT_WITH_WEEK
                            web -> INPUT_WITH_WEB
                            else -> INPUT
                        },
                    outputTokens = OUTPUT,
                    webSearchRequests = minOf(searches, SEARCHES)
                )
            val perSearch = WebSearchSupport.pricePerSearch(provider)
            val from = CostCalculator.cost(SMALL, model.pricing) ?: return null
            val to = CostCalculator.cost(large, model.pricing, perSearch) ?: return null
            return TaskCost(from, to, to * runsInAMonth(recurrence))
        }

        /** In one of 31 days. */
        private fun runsInAMonth(recurrence: Recurrence): Double = when (recurrence) {
            is Recurrence.Weekly -> recurrence.days.size * 31 / 7.0
            is Recurrence.Monthly, is Recurrence.Yearly -> 1.0
        }
    }
}
