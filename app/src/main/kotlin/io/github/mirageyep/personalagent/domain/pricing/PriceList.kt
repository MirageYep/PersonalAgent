package io.github.mirageyep.personalagent.domain.pricing

import io.github.mirageyep.personalagent.domain.llm.ProviderHosts
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Provider
import java.time.LocalDate

/** What one saved price cannot say. */
sealed interface PriceNote {
    /** Before [date] another price applies; the listed one is the price from then on. */
    data class Until(val date: LocalDate) : PriceNote

    /** From [date] on another price applies. */
    data class From(val date: LocalDate) : PriceNote

    /** At certain hours the price is [factor] times the listed one. */
    data class AtHours(val factor: Double) : PriceNote
}

/** One model of a provider's public price list, at the normal price: standard tier, no batch, any hour. */
data class ListedModel(
    val id: String,
    val pricing: ModelPricing,
    val contextWindow: Int?,
    val maxOutputTokens: Int?,
    val notes: List<PriceNote> = emptyList()
)

sealed interface PriceListResult {
    data class Ok(val models: Map<String, ListedModel>) : PriceListResult

    /** No answer. */
    data object Offline : PriceListResult

    /** An answer that is not a list the app can read. */
    data object Unusable : PriceListResult
}

/** The public price lists (PLAN §9.4.22). Every call is a request, so it is made only when the user asks for prices. */
fun interface PriceListSource {
    /** [today] decides which dated prices count. */
    suspend fun fetch(listId: String, today: LocalDate): PriceListResult
}

/** The vendors with a list: [listId] is its name at models.dev, [presetId] the vendor's in our own catalog. */
enum class PriceHost(val host: String, val listId: String, val presetId: String? = null) {
    ANTHROPIC("api.anthropic.com", "anthropic", "anthropic"),
    OPENAI("api.openai.com", "openai", "openai"),
    GOOGLE("generativelanguage.googleapis.com", "google", "gemini"),
    DEEPSEEK("api.deepseek.com", "deepseek", "deepseek"),
    GROQ("api.groq.com", "groq"),
    MISTRAL("api.mistral.ai", "mistral"),
    XAI("api.x.ai", "xai")
}

/** Which vendor a provider belongs to. Only the address counts: a relay made from a vendor's preset has other prices. */
object PriceHosts {
    fun of(provider: Provider): PriceHost? {
        val host = ProviderHosts.host(provider.baseUrl) ?: return null
        return PriceHost.entries.firstOrNull { it.host == host }
    }
}
