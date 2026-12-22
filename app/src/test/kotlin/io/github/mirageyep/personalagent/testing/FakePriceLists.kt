package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.pricing.ListedModel
import io.github.mirageyep.personalagent.domain.pricing.PriceListResult
import io.github.mirageyep.personalagent.domain.pricing.PriceListSource
import io.github.mirageyep.personalagent.domain.pricing.PriceNote
import java.time.LocalDate

/** Price lists without a network. A list that was not put here cannot be used. */
class FakePriceLists : PriceListSource {
    val answers = HashMap<String, PriceListResult>()
    val requests = ArrayList<String>()

    override suspend fun fetch(listId: String, today: LocalDate): PriceListResult {
        requests += listId
        return answers[listId] ?: PriceListResult.Unusable
    }

    fun put(listId: String, vararg models: ListedModel) {
        answers[listId] = PriceListResult.Ok(models.associateBy { it.id })
    }
}

fun listed(
    id: String,
    pricing: ModelPricing,
    contextWindow: Int? = null,
    maxOutputTokens: Int? = null,
    notes: List<PriceNote> = emptyList()
) = ListedModel(id, pricing, contextWindow, maxOutputTokens, notes)
