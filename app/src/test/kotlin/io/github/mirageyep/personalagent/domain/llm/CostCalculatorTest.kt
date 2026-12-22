package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import org.junit.Test

class CostCalculatorTest {
    private val sonnet =
        ModelPricing(inputPerMTok = 2.0, outputPerMTok = 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = null)

    private val haiku = ModelPricing(0.1, 0.5, 0.01, 0.125, LongPromptPrice(100_000, 5.0, 5.0))
    private val sol = ModelPricing(2.0, 10.0, 0.1, 2.5, LongPromptPrice(272_000, 2.0, 1.5))

    @Test
    fun `above the long-prompt limit the whole request costs a multiple`() {
        // PLAN §9.4.22. Cached tokens count towards the limit and cost the multiple too.
        val haikuCall = TokenUsage(inputTokens = 120_000, outputTokens = 1_000, cacheReadTokens = 100_000)
        assertThat(CostCalculator.cost(haikuCall, haiku, rule = CachePriceRule.ANTHROPIC)).isWithin(1e-12).of(0.0175)
        val solCall = TokenUsage(inputTokens = 300_000, outputTokens = 2_000)
        assertThat(CostCalculator.cost(solCall, sol, rule = CachePriceRule.OPENAI)).isWithin(1e-12).of(1.23)
        // Written for five minutes and for an hour: 1.25x and 2x the higher input price.
        val written =
            TokenUsage(150_000, 0, cacheReadTokens = 0, cacheWriteTokens = 150_000, cacheWrite1hTokens = 50_000)
        assertThat(CostCalculator.cost(written, haiku, rule = CachePriceRule.ANTHROPIC))
            .isWithin(1e-12).of((100_000 * 0.625 + 50_000 * 1.0) / 1e6)
        // What the provider reports still wins.
        assertThat(CostCalculator.cost(solCall.copy(reportedCostUsd = 0.5), sol)).isEqualTo(0.5)
    }

    @Test
    fun `at the long-prompt limit the normal price applies`() {
        assertThat(CostCalculator.cost(TokenUsage(100_000, 1_000), haiku)).isWithin(1e-12).of(0.0105)
        assertThat(CostCalculator.cost(TokenUsage(100_001, 1_000), haiku)).isWithin(1e-12).of(0.0525005)
        assertThat(CostCalculator.cost(TokenUsage(outputTokens = 1_000), haiku)).isWithin(1e-12).of(0.0005)
    }

    @Test
    fun `summed counts cost what the calls cost`() {
        val calls = List(3) { TokenUsage(9_000 + it, 700, 5_000, 1_000 * it, 100, null, 1, 400 * it) }
        val each = calls.sumOf { CostCalculator.cost(it, sonnet, 0.01, CachePriceRule.ANTHROPIC)!! }
        val sum = calls.map(TokenSums::of).reduce(TokenSums::plus)
        assertThat(CostCalculator.cost(sum, sonnet, 0.01, CachePriceRule.ANTHROPIC, longPrompt = false))
            .isWithin(1e-12).of(each)
    }

    @Test
    fun `caching saves on reads, and writes cost extra`() {
        val helium = ModelPricing(1.5, 7.5, 0.075, 1.875)
        val read = TokenSums(input = 10_000, cacheRead = 9_000)
        assertThat(CostCalculator.savedByCaching(read, helium, CachePriceRule.GEMINI, false))
            .isWithin(1e-12).of(0.012825)
        // The example of PLAN §9.4.9: $0.00848 without the cache, $0.00368 with it.
        val mixed = TokenSums(3_640, 120, cacheRead = 3_000, cacheWrite = 600, cacheWrite1h = 400)
        val exact = ModelPricing(2.0, 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = 2.5)
        assertThat(CostCalculator.savedByCaching(mixed, exact, CachePriceRule.ANTHROPIC, false))
            .isWithin(1e-12).of(0.0048)
        // Written and never read: caching cost money. Above the limit the difference grows with the price.
        val wasted = TokenSums(input = 1_000, cacheWrite = 1_000)
        assertThat(CostCalculator.savedByCaching(wasted, exact, CachePriceRule.ANTHROPIC, false))
            .isWithin(1e-12).of(-0.0005)
        val long = TokenSums(input = 120_000, cacheRead = 100_000)
        assertThat(CostCalculator.savedByCaching(long, haiku, CachePriceRule.ANTHROPIC, true))
            .isWithin(1e-12).of(0.045)
        assertThat(CostCalculator.savedByCaching(long, null, CachePriceRule.ANTHROPIC, false)).isNull()
    }

    @Test
    fun `plain input and output`() {
        assertThat(CostCalculator.cost(TokenUsage(1_000_000, 100_000), sonnet)).isWithin(1e-12).of(3.0)
    }

    @Test
    fun `cache reads are discounted and cache writes fall back to the input price`() {
        val usage =
            TokenUsage(inputTokens = 10_000, outputTokens = 1_000, cacheReadTokens = 8_000, cacheWriteTokens = 1_000)
        // (10000-8000-1000)*2 + 8000*0.1 + 1000*2 + 1000*10 = 2000 + 800 + 2000 + 10000 = 14800 / 1e6
        assertThat(CostCalculator.cost(usage, sonnet)).isWithin(1e-12).of(0.0148)
    }

    @Test
    fun `reported cost wins and unknown pricing yields null`() {
        assertThat(CostCalculator.cost(TokenUsage(10, 10, reportedCostUsd = 0.5), sonnet)).isEqualTo(0.5)
        assertThat(CostCalculator.cost(TokenUsage(10, 10), null)).isNull()
        assertThat(CostCalculator.cost(TokenUsage(10, 10), ModelPricing(inputPerMTok = 1.0))).isNull()
        assertThat(CostCalculator.cost(null, sonnet)).isNull()
    }

    @Test
    fun `without token counts the cost is unknown, except on a free model`() {
        assertThat(CostCalculator.cost(TokenUsage(), sonnet)).isNull()
        assertThat(CostCalculator.cost(TokenUsage(cacheReadTokens = 5, webSearchRequests = 1), sonnet, 0.01)).isNull()
        assertThat(CostCalculator.cost(TokenUsage(outputTokens = 0), sonnet)).isEqualTo(0.0)
        val free = ModelPricing(0.0, 0.0)
        assertThat(CostCalculator.cost(TokenUsage(), free)).isEqualTo(0.0)
        assertThat(CostCalculator.cost(TokenUsage(), ModelPricing(0.0, 1.0))).isNull()
        assertThat(CostCalculator.cost(TokenUsage(), null)).isNull()
        assertThat(CostCalculator.cost(TokenUsage(reportedCostUsd = 0.3), sonnet)).isEqualTo(0.3)
    }

    @Test
    fun `cache counts larger than input never go negative`() {
        assertThat(
            CostCalculator.cost(TokenUsage(inputTokens = 10, outputTokens = 0, cacheReadTokens = 50), sonnet)
        ).isWithin(1e-15).of(50 * 0.1 / 1e6)
    }

    @Test
    fun `Anthropic's rule prices reads, 5-minute and one-hour writes`() {
        // PLAN §9.4.9: 40 uncached, 3,000 read, 600 written (400 of them for an hour), 120 out.
        val usage =
            TokenUsage(
                inputTokens = 3_640,
                outputTokens = 120,
                cacheReadTokens = 3_000,
                cacheWriteTokens = 600,
                cacheWrite1hTokens = 400
            )
        val exact = ModelPricing(2.0, 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = 2.5)
        assertThat(CostCalculator.cost(usage, exact, rule = CachePriceRule.ANTHROPIC)).isWithin(1e-12).of(0.00368)
        // Without cache prices the rule fills them in from the $2 input price: reads 0.1x, writes 1.25x and 2x.
        val bare = ModelPricing(2.0, 10.0)
        assertThat(CostCalculator.cost(usage, bare, rule = CachePriceRule.ANTHROPIC))
            .isWithin(1e-12).of((40 * 2 + 3_000 * 0.2 + 200 * 2.5 + 400 * 4 + 120 * 10) / 1e6)
        // Every other format: the input price for all cache counts, one-hour writes included.
        assertThat(CostCalculator.cost(usage, bare)).isWithin(1e-12).of((3_640 * 2 + 120 * 10) / 1e6)
    }

    @Test
    fun `OpenAI's rule prices reads, 30-minute and 12-hour writes`() {
        // PLAN §9.4.20: GPT-6.2 Sol, 6,000 in (5,200 read, 800 written), 400 out, one search.
        val usage =
            TokenUsage(
                inputTokens = 6_000,
                outputTokens = 400,
                cacheReadTokens = 5_200,
                cacheWriteTokens = 800,
                cacheWrite1hTokens = 0,
                webSearchRequests = 1
            )
        val exact = ModelPricing(2.0, 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = 2.5)
        assertThat(CostCalculator.cost(usage, exact, 0.01, CachePriceRule.OPENAI)).isWithin(1e-12).of(0.01652)
        val bare = ModelPricing(2.0, 10.0)
        assertThat(CostCalculator.cost(usage, bare, 0.01, CachePriceRule.OPENAI)).isWithin(1e-12).of(0.01704)
        // 12-hour writes cost twice the 30-minute price (2.5x against 1.25x the input price).
        val long = usage.copy(cacheWrite1hTokens = 800, webSearchRequests = null)
        assertThat(CostCalculator.cost(long, exact, rule = CachePriceRule.OPENAI))
            .isWithin(1e-12).of((5_200 * 0.1 + 800 * 5.0 + 400 * 10) / 1e6)
    }

    @Test
    fun `Google's rule prices cached input, thoughts count as output`() {
        // PLAN §9.4.21: Gemini Helium, 12,000 in (9,000 cached), 300 of text and 500 of thinking out.
        val usage =
            TokenUsage(inputTokens = 12_000, outputTokens = 800, reasoningTokens = 500, cacheReadTokens = 9_000)
        val exact = ModelPricing(1.5, 7.5, cacheReadPerMTok = 0.075, cacheWritePerMTok = 1.875)
        val cost = CostCalculator.cost(usage, exact, rule = CachePriceRule.GEMINI)
        assertThat(cost).isWithin(1e-12).of(0.011175)
        assertThat(CostCalculator.format(cost!!)).isEqualTo("$0.01118")
        val bare = ModelPricing(1.5, 7.5)
        assertThat(CostCalculator.cost(usage, bare, rule = CachePriceRule.GEMINI)).isWithin(1e-12).of(0.01185)
        assertThat(CostCalculator.cost(usage, bare)).isWithin(1e-12).of(0.024)
        // Once Google reports cache writes (paid from 2027-01-12), they cost 1.25x.
        val written = usage.copy(cacheWriteTokens = 1_000)
        assertThat(CostCalculator.cost(written, bare, rule = CachePriceRule.GEMINI))
            .isWithin(1e-12).of((2_000 * 1.5 + 9_000 * 0.15 + 1_000 * 1.875 + 800 * 7.5) / 1e6)
    }

    @Test
    fun `one-hour writes above all writes are clamped and search fees still add`() {
        val usage = TokenUsage(inputTokens = 100, outputTokens = 0, cacheWriteTokens = 100, cacheWrite1hTokens = 500)
        val p = ModelPricing(1.0, 1.0)
        assertThat(CostCalculator.cost(usage, p, perSearchUsd = 0.01, rule = CachePriceRule.ANTHROPIC))
            .isWithin(1e-12).of(100 * 2.0 / 1e6)
        assertThat(CostCalculator.cost(usage.copy(webSearchRequests = 2), p, 0.01, CachePriceRule.ANTHROPIC))
            .isWithin(1e-12).of(100 * 2.0 / 1e6 + 0.02)
    }

    @Test
    fun formatting() {
        assertThat(CostCalculator.format(0.0)).isEqualTo("$0")
        assertThat(CostCalculator.format(0.00004)).isEqualTo("<$0.0001")
        assertThat(CostCalculator.format(0.0042)).isEqualTo("$0.0042")
        assertThat(CostCalculator.format(0.0123)).isEqualTo("$0.0123")
        assertThat(CostCalculator.format(0.5)).isEqualTo("$0.50")
        assertThat(CostCalculator.format(1.5)).isEqualTo("$1.50")
        assertThat(CostCalculator.format(12.345)).isEqualTo("$12.35")
        assertThat(CostCalculator.format(1234.5)).isEqualTo("$1235")
    }
}
