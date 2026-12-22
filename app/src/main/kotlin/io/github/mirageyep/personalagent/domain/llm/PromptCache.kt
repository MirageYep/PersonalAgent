package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.Provider

/** How long a cache entry is kept. */
enum class CacheLifetime { FIVE_MINUTES, ONE_HOUR }

/** What a request asks of the provider's prompt cache; [lifetime] is for the system prompt and questions. */
data class PromptCacheSpec(val lifetime: CacheLifetime)

/** Anthropic prompt caching (PLAN §9.4). */
object PromptCacheSupport {
    /** Null when the setting is Off, the format is not Anthropic Messages, or the provider option says no. */
    fun spec(provider: Provider, settings: AppSettings): PromptCacheSpec? {
        val lifetime =
            when (settings.promptCache) {
                PromptCacheMode.OFF -> return null
                PromptCacheMode.FIVE_MINUTES -> CacheLifetime.FIVE_MINUTES
                PromptCacheMode.ONE_HOUR -> CacheLifetime.ONE_HOUR
            }
        if (provider.apiFormat != ApiFormat.ANTHROPIC_MESSAGES) return null
        // Automatic means on for Anthropic's own API: other servers' cache billing is unknown.
        val on = provider.options.promptCaching ?: ProviderHosts.isAnthropicApi(provider)
        return if (on) PromptCacheSpec(lifetime) else null
    }

    /**
     * [CachePriceRule.ANTHROPIC] for Anthropic Messages providers, [CachePriceRule.OPENAI] for OpenAI's API in either
     * OpenAI format, [CachePriceRule.GEMINI] for Google's in either format, [CachePriceRule.INPUT_PRICE] for the rest.
     */
    fun priceRule(provider: Provider): CachePriceRule = when {
        provider.apiFormat == ApiFormat.ANTHROPIC_MESSAGES -> CachePriceRule.ANTHROPIC
        ProviderHosts.isOpenAiApi(provider) -> CachePriceRule.OPENAI
        ProviderHosts.isGeminiApi(provider) -> CachePriceRule.GEMINI
        else -> CachePriceRule.INPUT_PRICE
    }
}
