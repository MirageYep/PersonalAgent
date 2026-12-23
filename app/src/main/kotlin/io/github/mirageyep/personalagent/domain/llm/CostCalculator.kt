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

/** Cost math (PLAN §4.9, §9.4.9, §9.4.22). Prices are USD per million tokens. */
object CostCalculator {
    /**
     * What one call costs. A provider-reported cost wins; unknown input or output prices give null, and so do missing
     * token counts unless the model is free. Above the model's long-prompt limit the whole call costs a multiple.
     */
    fun cost(
        usage: TokenUsage?,
        pricing: ModelPricing?,
        perSearchUsd: Double? = null,
        rule: CachePriceRule = CachePriceRule.INPUT_PRICE
    ): Double? {
        if (usage == null) return null
        usage.reportedCostUsd?.let { return it }
        if (usage.inputTokens == null && usage.outputTokens == null && !isFree(pricing)) return null
        val long = pricing?.longPrompt?.let { (usage.inputTokens ?: 0) > it.aboveTokens } ?: false
        return cost(TokenSums.of(usage), pricing, perSearchUsd, rule, long)
    }

    /** Both prices are 0: a call costs nothing, whatever its tokens. */
    fun isFree(pricing: ModelPricing?): Boolean = pricing?.inputPerMTok == 0.0 && pricing.outputPerMTok == 0.0

    /**
     * `uncached·pIn + cacheRead·pRead + write5m·pWrite + write1h·pWriteLong + out·pOut`, over 1e6, plus search fees.
     * [tokens] may be the sum of many calls, as long as [longPrompt] holds for all or none of them.
     */
    fun cost(
        tokens: TokenSums,
        pricing: ModelPricing?,
        perSearchUsd: Double?,
        rule: CachePriceRule,
        longPrompt: Boolean
    ): Double? {
        val p = Prices.of(pricing, rule, longPrompt) ?: return null
        val write1h = tokens.cacheWrite1h.coerceIn(0, tokens.cacheWrite)
        val uncached = max(0, tokens.input - tokens.cacheRead - tokens.cacheWrite)
        val total =
            uncached * p.input +
                tokens.cacheRead * p.read +
                (tokens.cacheWrite - write1h) * p.write +
                write1h * p.writeLong +
                tokens.output * p.output
        // Server-side web searches are billed per search on top of tokens.
        return total / 1_000_000.0 + tokens.searches * (perSearchUsd ?: 0.0)
    }

    /**
     * What reading [tokens] from the cache saved against the input price, less what writing them cost on top of it.
     * Negative when caching cost more than it saved; null when the prices are unknown.
     */
    fun savedByCaching(tokens: TokenSums, pricing: ModelPricing?, rule: CachePriceRule, longPrompt: Boolean): Double? {
        val p = Prices.of(pricing, rule, longPrompt) ?: return null
        val write1h = tokens.cacheWrite1h.coerceIn(0, tokens.cacheWrite)
        val saved =
            tokens.cacheRead * (p.input - p.read) -
                (tokens.cacheWrite - write1h) * (p.write - p.input) -
                write1h * (p.writeLong - p.input)
        return saved / 1_000_000.0
    }

    /** Every price of a model, with what it lacks filled in from the rule. */
    private class Prices(
        val input: Double,
        val output: Double,
        val read: Double,
        val write: Double,
        val writeLong: Double
    ) {
        companion object {
            fun of(pricing: ModelPricing?, rule: CachePriceRule, longPrompt: Boolean): Prices? {
                val input = pricing?.inputPerMTok ?: return null
                val output = pricing.outputPerMTok ?: return null
                val long = pricing.longPrompt?.takeIf { longPrompt }
                val times = long?.inputFactor ?: 1.0
                val write = pricing.cacheWritePerMTok ?: (rule.write * input)
                return Prices(
                    input = input * times,
                    output = output * (long?.outputFactor ?: 1.0),
                    read = (pricing.cacheReadPerMTok ?: (rule.read * input)) * times,
                    write = write * times,
                    writeLong = write * rule.writeLong / rule.write * times
                )
            }
        }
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
