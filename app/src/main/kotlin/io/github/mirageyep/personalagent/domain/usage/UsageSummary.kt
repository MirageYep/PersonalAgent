package io.github.mirageyep.personalagent.domain.usage

import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSupport
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import java.time.LocalDate

/** How the usage page lists the calls. */
enum class UsageGrouping { MODEL, PROVIDER, PURPOSE, DATE }

/** What a row of the usage page is about. */
sealed interface UsageSubject {
    /**
     * One model of one provider: the same model under two providers is two rows. [name] is the saved model's; [provider]
     * is null when it was deleted.
     */
    data class OfModel(val providerId: String?, val modelId: String?, val name: String?, val provider: String?) :
        UsageSubject

    /** Deleted providers share one row, with neither [id] nor [name]. */
    data class OfProvider(val id: String?, val name: String?) : UsageSubject

    data class OfPurpose(val purpose: UsagePurpose) : UsageSubject

    /** A day, or the first day of a month. */
    data class OfDate(val date: LocalDate) : UsageSubject
}

data class UsageRow(val subject: UsageSubject, val amount: UsageAmount, val tokens: TokenSums)

/** One bar of the chart; [date] as in [UsageSubject.OfDate]. */
data class UsageBar(val date: LocalDate, val amount: UsageAmount)

/**
 * What the calls of a range cost and used (PLAN §9.4.22). Recorded costs stay as they are. A call without one is priced
 * at the saved model's price of today; what remains unknown is counted, never taken as $0.
 */
data class UsageSummary(
    val total: UsageAmount,
    val tokens: TokenSums,
    /** At today's prices; negative when caching cost more than it saved, null when no priced model used the cache. */
    val savedByCachingUsd: Double?,
    val bars: List<UsageBar>,
    /** Dearest first; dates newest first. */
    val rows: Map<UsageGrouping, List<UsageRow>>
) {
    /** One group of calls with its price and what it is listed under. */
    private class Priced(
        val sum: UsageSum,
        val provider: Provider?,
        val model: ModelConfig?,
        val amount: UsageAmount,
        val saved: Double?
    ) {
        fun subject(grouping: UsageGrouping, days: UsageDays): UsageSubject = when (grouping) {
            UsageGrouping.MODEL ->
                UsageSubject.OfModel(provider?.id, sum.modelId, model?.displayName, provider?.name)

            UsageGrouping.PROVIDER -> UsageSubject.OfProvider(provider?.id, provider?.name)

            UsageGrouping.PURPOSE -> UsageSubject.OfPurpose(sum.purpose)

            UsageGrouping.DATE -> UsageSubject.OfDate(days.barOf(sum.day))
        }
    }

    companion object {
        fun of(
            sums: List<UsageSum>,
            days: UsageDays,
            models: List<ModelConfig>,
            providers: List<Provider>
        ): UsageSummary {
            val savedModels = models.associateBy { it.providerId to it.modelId }
            val savedProviders = providers.associateBy { it.id }
            val priced =
                sums.map { price(it, savedProviders[it.providerId], savedModels[it.providerId to it.modelId]) }
            val rows = UsageGrouping.entries.associateWith { grouping -> list(priced, grouping, days) }
            val byDate = rows.getValue(UsageGrouping.DATE).associate { it.date to it.amount }
            return UsageSummary(
                total = priced.fold(UsageAmount()) { all, one -> all + one.amount },
                tokens = priced.fold(TokenSums()) { all, one -> all + one.sum.tokens },
                savedByCachingUsd = priced.mapNotNull { it.saved }.takeIf { it.isNotEmpty() }?.sum(),
                bars = days.bars.map { UsageBar(it, byDate[it] ?: UsageAmount()) },
                rows = rows
            )
        }

        private fun price(sum: UsageSum, provider: Provider?, model: ModelConfig?): Priced {
            val rule = provider?.let(PromptCacheSupport::priceRule)
            val pricing = model?.pricing
            val usesCache = sum.tokens.cacheRead > 0 || sum.tokens.cacheWrite > 0
            val saved =
                rule?.takeIf { usesCache }?.let {
                    CostCalculator.savedByCaching(sum.tokens, pricing, it, sum.longPrompt)
                }
            val counted = sum.calls - sum.silent
            val amount =
                if (sum.recorded) {
                    UsageAmount(recordedUsd = sum.costUsd, calls = sum.calls)
                } else {
                    val perSearch = provider?.let(WebSearchSupport::pricePerSearch)
                    val cost =
                        rule?.let { CostCalculator.cost(sum.tokens, pricing, perSearch, it, sum.longPrompt) }
                    when {
                        cost == null -> UsageAmount(calls = sum.calls, unpriced = counted, silent = sum.silent)

                        // A free model costs nothing, whatever its tokens.
                        CostCalculator.isFree(pricing) ->
                            UsageAmount(estimatedUsd = cost, calls = sum.calls, estimated = sum.calls)

                        else ->
                            UsageAmount(
                                estimatedUsd = cost,
                                calls = sum.calls,
                                estimated = counted,
                                silent = sum.silent
                            )
                    }
                }
            return Priced(sum, provider, model, amount, saved)
        }

        private val UsageRow.date: LocalDate get() = (subject as UsageSubject.OfDate).date

        private fun list(priced: List<Priced>, grouping: UsageGrouping, days: UsageDays): List<UsageRow> {
            val rows =
                priced.groupBy { it.subject(grouping, days) }.map { (subject, group) ->
                    UsageRow(
                        subject,
                        group.fold(UsageAmount()) { all, one -> all + one.amount },
                        group.fold(TokenSums()) { all, one -> all + one.sum.tokens }
                    )
                }
            return if (grouping == UsageGrouping.DATE) {
                rows.sortedByDescending { it.date }
            } else {
                rows.sortedWith(
                    compareByDescending<UsageRow> { it.amount.costUsd ?: -1.0 }.thenByDescending { it.amount.calls }
                )
            }
        }
    }
}
