package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.Provider

/** How long a cache entry is kept. */
enum class CacheLifetime { FIVE_MINUTES, ONE_HOUR }

/** What a request asks of the provider's prompt cache; [lifetime] is for the system prompt and questions. */
data class PromptCacheSpec(val lifetime: CacheLifetime)

/** Anthropic prompt caching (PLAN §9.4). */
object PromptCacheSupport {
    /** [CachePriceRule.ANTHROPIC] for Anthropic Messages providers, [CachePriceRule.INPUT_PRICE] for every other format. */
    fun priceRule(provider: Provider): CachePriceRule =
        if (provider.apiFormat == ApiFormat.ANTHROPIC_MESSAGES) CachePriceRule.ANTHROPIC else CachePriceRule.INPUT_PRICE
}
