package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ModelPricing
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.max

/**
 * How a provider prices the cache, as multiples of the input price: [read], short-lived [write] and long-lived
 * [writeLong] (5 minutes and 1 hour at Anthropic, 30 minutes and 12 hours at OpenAI).
 * They fill in cache prices a model lacks (PLAN §9.4.9).
 */
enum class CachePriceRule(val read: Double, val write: Double, val writeLong: Double) {
    /** Missing cache prices are the input price (providers without a known cache price). */
    INPUT_PRICE(1.0, 1.0, 1.0),

    /** Anthropic's multipliers: reads 0.1×, 5-minute writes 1.25×, one-hour writes 2×. */
    ANTHROPIC(0.1, 1.25, 2.0),

    /** OpenAI's API (GPT-5.6 and later): reads 0.1×, 30-minute writes 1.25×, 12-hour writes 2.5× (PLAN §9.4.20). */
    OPENAI(0.1, 1.25, 2.5),

    /**
     * Google's API: reads 0.1× (Gemini 4 has 0.05×, in the catalog); writes 1.25× on Gemini 4 from 2027-01-12, which
     * the API does not report yet (PLAN §9.4.21).
     */
    GEMINI(0.1, 1.25, 1.25)
}

/** Cost math (PLAN §4.9, §9.4.9). Prices are USD per million tokens. */
object CostCalculator {
    /**
     * `uncached·pIn + cacheRead·pRead + write5m·pWrite + write1h·pWriteLong + out·pOut`, over 1e6, plus search fees.
     * Missing cache prices come from [rule]; a provider-reported cost wins; unknown input or output prices give null.
     */
    fun cost(
        usage: TokenUsage?,
        pricing: ModelPricing?,
        perSearchUsd: Double? = null,
        rule: CachePriceRule = CachePriceRule.INPUT_PRICE
    ): Double? {
        if (usage == null) return null
        usage.reportedCostUsd?.let { return it }
        val pIn = pricing?.inputPerMTok ?: return null
        val pOut = pricing.outputPerMTok ?: return null
        val pRead = pricing.cacheReadPerMTok ?: (rule.read * pIn)
        val pWrite = pricing.cacheWritePerMTok ?: (rule.write * pIn)
        val pWriteLong = pWrite * rule.writeLong / rule.write
        val input = usage.inputTokens ?: 0
        val cacheRead = usage.cacheReadTokens ?: 0
        val cacheWrite = usage.cacheWriteTokens ?: 0
        val write1h = (usage.cacheWrite1hTokens ?: 0).coerceIn(0, cacheWrite)
        val uncached = max(0, input - cacheRead - cacheWrite)
        val total =
            uncached * pIn +
                cacheRead * pRead +
                (cacheWrite - write1h) * pWrite +
                write1h * pWriteLong +
                (usage.outputTokens ?: 0) * pOut
        // Server-side web searches are billed per search on top of tokens.
        val searches = (usage.webSearchRequests ?: 0) * (perSearchUsd ?: 0.0)
        return total / 1_000_000.0 + searches
    }

    /** `$0`, `<$0.0001`, `$0.0042` (4 decimals under a cent), otherwise 4 significant digits (`$1.50`, `$12.35`). */
    fun format(usd: Double): String {
        if (usd <= 0.0) return "$0"
        if (usd < 0.0001) return "<$0.0001"
        if (usd < 0.01) return "$" + String.format(Locale.ROOT, "%.4f", usd)
        val rounded = BigDecimal.valueOf(usd).round(MathContext(4, RoundingMode.HALF_UP))
        val shown =
            if (rounded < BigDecimal(1000)) {
                rounded.setScale(max(2, rounded.stripTrailingZeros().scale()), RoundingMode.HALF_UP)
            } else {
                rounded.setScale(0, RoundingMode.HALF_UP)
            }
        return "$" + shown.toPlainString()
    }
}
