package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ModelPricing
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.max

/** Cost math (PLAN §4.9). Prices are USD per million tokens. */
object CostCalculator {
    /**
     * `(in − cacheRead − cacheWrite)·pIn + cacheRead·pCacheRead + cacheWrite·pCacheWrite + out·pOut`, over 1e6.
     * Missing cache prices fall back to the input price; a provider-reported cost wins; unknown prices give null.
     */
    fun cost(usage: TokenUsage?, pricing: ModelPricing?, perSearchUsd: Double? = null): Double? {
        if (usage == null) return null
        usage.reportedCostUsd?.let { return it }
        val pIn = pricing?.inputPerMTok ?: return null
        val pOut = pricing.outputPerMTok ?: return null
        val input = usage.inputTokens ?: 0
        val cacheRead = usage.cacheReadTokens ?: 0
        val cacheWrite = usage.cacheWriteTokens ?: 0
        val uncached = max(0, input - cacheRead - cacheWrite)
        val total =
            uncached * pIn +
                cacheRead * (pricing.cacheReadPerMTok ?: pIn) +
                cacheWrite * (pricing.cacheWritePerMTok ?: pIn) +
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
