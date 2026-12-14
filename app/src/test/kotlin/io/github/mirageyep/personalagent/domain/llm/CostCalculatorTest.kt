package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import org.junit.Test

class CostCalculatorTest {
    private val sonnet =
        ModelPricing(inputPerMTok = 2.0, outputPerMTok = 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = null)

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
    fun `cache counts larger than input never go negative`() {
        assertThat(
            CostCalculator.cost(TokenUsage(inputTokens = 10, outputTokens = 0, cacheReadTokens = 50), sonnet)
        ).isWithin(1e-15).of(50 * 0.1 / 1e6)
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
