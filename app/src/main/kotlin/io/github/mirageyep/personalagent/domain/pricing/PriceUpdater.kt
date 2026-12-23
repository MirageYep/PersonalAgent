package io.github.mirageyep.personalagent.domain.pricing

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** The providers whose vendor has a price list, and the others. */
data class PriceTargets(val listed: List<Provider>, val others: List<Provider>) {
    companion object {
        fun of(providers: List<Provider>): PriceTargets {
            val (listed, others) = providers.partition { PriceHosts.of(it) != null }
            return PriceTargets(listed, others)
        }
    }
}

sealed interface PriceCheck {
    /** [unusable]: providers whose list could not be read. */
    data class Done(val plan: PricePlan, val unusable: List<Provider>) : PriceCheck

    data object Offline : PriceCheck
}

/** Reads the price lists of the user's providers and saves the changes the user chose (PLAN §9.4.22). */
class PriceUpdater
@Inject
constructor(
    private val source: PriceListSource,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val catalog: CatalogRepository,
    private val clock: Clock
) {
    /** One request per vendor, one after the other. Changes nothing. */
    suspend fun check(): PriceCheck {
        val targets = PriceTargets.of(providers.observeProviders().first()).listed
        val today = Instant.ofEpochMilli(clock.now()).atZone(ZoneOffset.UTC).toLocalDate()
        val lists = LinkedHashMap<PriceHost, Map<String, ListedModel>>()
        for (host in targets.mapNotNull(PriceHosts::of).distinct()) {
            when (val result = source.fetch(host.listId, today)) {
                is PriceListResult.Ok -> lists[host] = result.models
                PriceListResult.Offline -> return PriceCheck.Offline
                PriceListResult.Unusable -> Unit
            }
        }
        return PriceCheck.Done(
            PricePlan.build(models.observeModels().first(), targets, lists, catalog.models()),
            unusable = targets.filter { PriceHosts.of(it) !in lists }
        )
    }

    /**
     * Saves [changes] and returns how many. A model that is gone, or whose price is no longer the one the change was
     * made for, is left alone.
     */
    suspend fun save(changes: List<PriceChange>, withLimits: Boolean): Int {
        val now = clock.now()
        val updated =
            changes.mapNotNull { change ->
                val model = models.getModel(change.model.id)?.takeIf { it.pricing == change.model.pricing }
                model?.copy(
                    pricing = change.pricing,
                    pricingUpdatedAt = if (change.changesPrice) now else model.pricingUpdatedAt,
                    contextWindow = model.contextWindow ?: change.contextWindow.takeIf { withLimits },
                    maxOutputTokens = model.maxOutputTokens ?: change.maxOutputTokens.takeIf { withLimits },
                    updatedAt = now
                )
            }
        models.saveModels(updated)
        return updated.size
    }
}
