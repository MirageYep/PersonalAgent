package io.github.mirageyep.personalagent.domain.pricing

import io.github.mirageyep.personalagent.domain.model.ModelCatalog
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Provider

/** What the lists would change in one saved model. */
data class PriceChange(
    /** As it was saved when the lists were read. */
    val model: ModelConfig,
    val providerName: String,
    val pricing: ModelPricing,
    /** Limits the list knows and the model lacks. */
    val contextWindow: Int?,
    val maxOutputTokens: Int?,
    val notes: List<PriceNote>,
    /** The saved price may be the user's own. */
    val own: Boolean,
    /** Much higher or lower than the saved price: worth a look before it is taken. */
    val far: Boolean
) {
    val changesPrice: Boolean get() = pricing != model.pricing
    val addsLimits: Boolean get() = contextWindow != null || maxOutputTokens != null

    /** Whether it is chosen before the user looks. An empty limit replaces nothing. */
    val preselected: Boolean get() = !changesPrice || !(own || far)
}

/** What the lists say about the saved models (PLAN §9.4.22). Nothing is changed before the user has seen it. */
data class PricePlan(
    val changes: List<PriceChange>,
    /** Models their provider's list does not have. They stay as they are. */
    val unlisted: List<ModelConfig>
) {
    companion object {
        /** A price this many times higher or lower is not chosen by itself. */
        private const val FAR = 10

        /** [lists] holds what was read, by vendor and model id. Models of other providers are left out. */
        fun build(
            models: List<ModelConfig>,
            providers: List<Provider>,
            lists: Map<PriceHost, Map<String, ListedModel>>,
            catalog: ModelCatalog
        ): PricePlan {
            val changes = ArrayList<PriceChange>()
            val unlisted = ArrayList<ModelConfig>()
            for (provider in providers) {
                val host = PriceHosts.of(provider) ?: continue
                val list = lists[host] ?: continue
                for (model in models.filter { it.providerId == provider.id }) {
                    // The exact id: a similar name can have another price. Google's own list writes "models/…".
                    val id = model.modelId.removePrefix("models/")
                    val listed = list[id]
                    if (listed == null) {
                        unlisted += model
                        continue
                    }
                    val shipped = catalog.models.firstOrNull { it.presetId == host.presetId && it.modelId == id }
                    val change = change(model, provider, listed, shipped?.pricing)
                    if (change.changesPrice || change.addsLimits) changes += change
                }
            }
            return PricePlan(changes, unlisted)
        }

        private fun change(
            model: ModelConfig,
            provider: Provider,
            listed: ListedModel,
            shipped: ModelPricing?
        ): PriceChange {
            val saved = model.pricing
            val none = saved?.inputPerMTok == null && saved?.outputPerMTok == null
            val known = none || model.pricingUpdatedAt != null || (shipped != null && saved?.basic() == shipped.basic())
            return PriceChange(
                model = model,
                providerName = provider.name,
                pricing = merge(saved, listed.pricing),
                contextWindow = listed.contextWindow.takeIf { model.contextWindow == null },
                maxOutputTokens = listed.maxOutputTokens.takeIf { model.maxOutputTokens == null },
                notes = listed.notes,
                own = !known,
                far =
                    isFar(saved?.inputPerMTok, listed.pricing.inputPerMTok) ||
                        isFar(saved?.outputPerMTok, listed.pricing.outputPerMTok)
            )
        }

        /**
         * A cache price the list leaves out stays, unless the input price changes: then the provider's rule derives it
         * from the new one.
         */
        private fun merge(saved: ModelPricing?, listed: ModelPricing): ModelPricing {
            val kept = saved?.takeIf { it.inputPerMTok == listed.inputPerMTok }
            return listed.copy(
                cacheReadPerMTok = listed.cacheReadPerMTok ?: kept?.cacheReadPerMTok,
                cacheWritePerMTok = listed.cacheWritePerMTok ?: kept?.cacheWritePerMTok
            )
        }

        private fun ModelPricing.basic() = copy(longPrompt = null)

        private fun isFar(saved: Double?, listed: Double?): Boolean {
            if (saved == null || listed == null) return false
            return maxOf(saved, listed) > FAR * minOf(saved, listed)
        }
    }
}
