package io.github.mirageyep.personalagent.domain.usage

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

class UsageSummaryTest {
    private val days =
        UsageDays.of(UsageRange.MONTH, Instant.parse("2026-12-22T12:00:00Z").toEpochMilli(), ZoneOffset.UTC, null)

    private val claude = testProvider(id = "claude", name = "Anthropic")
    private val deepseek =
        testProvider(id = "ds", name = "DeepSeek")
            .copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com")
    private val local =
        testProvider(id = "lan", name = "Ollama")
            .copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "http://192.168.1.5:11434/v1")
    private val haiku =
        testModel("m1", "claude", "claude-haiku-5-5", "Haiku", pricing = ModelPricing(0.1, 0.5, 0.01, 0.125, LONG))
    private val sonnet = testModel("m2", "claude", "claude-sonnet-5-5", "My Sonnet", pricing = ModelPricing(2.0, 10.0))
    private val flash =
        testModel("m3", "ds", "deepseek-flash", "Flash", pricing = ModelPricing(0.15, 0.6, 0.003, null))
    private val pro = testModel("m4", "ds", "deepseek-v4-pro", "V4 Pro", pricing = null)
    private val free = testModel("m5", "lan", "llama", "Llama", pricing = ModelPricing(0.0, 0.0))

    private fun sum(
        model: String,
        provider: String?,
        day: Int = 1,
        cost: Double? = null,
        calls: Int = 1,
        silent: Int = 0,
        tokens: TokenSums = TokenSums(),
        purpose: UsagePurpose = UsagePurpose.CHAT,
        long: Boolean = false
    ) = UsageSum(
        LocalDate.of(2026, 12, day), purpose, provider, model, cost != null, long, calls, silent, cost ?: 0.0, tokens
    )

    private fun summary(vararg sums: UsageSum) =
        UsageSummary.of(sums.toList(), days, listOf(haiku, sonnet, flash, pro, free), listOf(claude, deepseek, local))

    private fun UsageSummary.amount(grouping: UsageGrouping, isIt: (UsageSubject) -> Boolean) =
        rows.getValue(grouping).single { isIt(it.subject) }.amount

    @Test
    fun `recorded costs stay, others are estimated, and what is unknown is counted`() {
        val s =
            summary(
                sum("claude-sonnet-5-5", "claude", cost = 1.25, calls = 3),
                // PLAN §9.4.22: 200,000 in (150,000 cached), 8,000 out on DeepSeek Flash.
                sum("deepseek-flash", "ds", calls = 4, silent = 1, tokens = TokenSums(200_000, 8_000, 150_000)),
                sum("deepseek-v4-pro", "ds", calls = 5, silent = 2, tokens = TokenSums(1_000, 10)),
                sum("llama", "lan", calls = 2, silent = 2)
            )
        assertThat(s.total.recordedUsd).isEqualTo(1.25)
        assertThat(s.total.estimatedUsd).isWithin(1e-12).of(0.01275)
        // Three Flash calls with tokens, and the free model's two, which cost $0 without any.
        assertThat(s.total.copy(recordedUsd = 0.0, estimatedUsd = 0.0))
            .isEqualTo(UsageAmount(calls = 14, estimated = 5, unpriced = 3, silent = 3))
        assertThat(s.total.costUsd!!).isWithin(1e-12).of(1.26275)
        assertThat(s.tokens).isEqualTo(TokenSums(201_000, 8_010, 150_000))
        // Nothing known about V4 Pro is not $0.
        assertThat(s.amount(UsageGrouping.MODEL) { it is UsageSubject.OfModel && it.name == "V4 Pro" }.costUsd).isNull()
        assertThat(s.amount(UsageGrouping.PROVIDER) { it == UsageSubject.OfProvider("lan", "Ollama") }.costUsd)
            .isEqualTo(0.0)
    }

    @Test
    fun `every grouping and the bars add up to the total`() {
        val s =
            summary(
                sum("claude-haiku-5-5", "claude", 1, 0.0175, purpose = UsagePurpose.TITLE),
                sum("claude-haiku-5-5", "claude", 9, tokens = TokenSums(120_000, 1_000, 100_000), long = true),
                sum("claude-sonnet-5-5", "claude", 9, 0.5, 2),
                sum("deepseek-flash", "ds", 22, calls = 3, silent = 1, tokens = TokenSums(9_000, 90)),
                sum("deepseek-v4-pro", "ds", 22, calls = 2, tokens = TokenSums(7, 7), purpose = UsagePurpose.MEMORY),
                sum("gone", "deleted", 2, 0.25)
            )
        assertThat(s.total.calls).isEqualTo(10)
        val groupings = s.rows.map { (grouping, rows) -> grouping.name to rows.map { it.amount } }
        for ((name, amounts) in groupings + ("bars" to s.bars.map { it.amount })) {
            val all = amounts.reduce(UsageAmount::plus)
            assertWithMessage(name).that(all.costUsd!!).isWithin(1e-12).of(s.total.costUsd!!)
            assertWithMessage(name).that(all.copy(recordedUsd = 0.0, estimatedUsd = 0.0))
                .isEqualTo(s.total.copy(recordedUsd = 0.0, estimatedUsd = 0.0))
        }
        for (rows in s.rows.values) {
            assertThat(rows.map { it.tokens }.reduce(TokenSums::plus)).isEqualTo(s.tokens)
        }
        assertThat(s.bars).hasSize(31)
        // Dearest first, and dates newest first.
        val costs = s.rows.getValue(UsageGrouping.MODEL).map { it.amount.costUsd ?: -1.0 }
        assertThat(costs).isInOrder(reverseOrder<Double>())
        assertThat(s.rows.getValue(UsageGrouping.DATE).map { (it.subject as UsageSubject.OfDate).date.dayOfMonth })
            .containsExactly(22, 9, 2, 1).inOrder()
        // Above Haiku's limit the estimate takes the higher price.
        val haiku = s.amount(UsageGrouping.MODEL) { it is UsageSubject.OfModel && it.name == "Haiku" }
        assertThat(haiku.estimatedUsd).isWithin(1e-12).of(0.0175)
    }

    @Test
    fun `a model under two providers is two rows, and deleted ones keep their costs`() {
        val other = testProvider(id = "relay", name = "Relay")
        val same = haiku.copy(id = "m9", providerId = "relay", displayName = "Haiku via relay")
        val s =
            UsageSummary.of(
                listOf(
                    sum("claude-haiku-5-5", "claude", cost = 0.6),
                    sum("claude-haiku-5-5", "relay", cost = 0.4),
                    sum("claude-haiku-5-5", "gone1", cost = 0.3),
                    sum("claude-haiku-5-5", "gone2", cost = 0.2),
                    // The provider is there, the model is not: its id stands in for the name.
                    sum("claude-old", "claude", tokens = TokenSums(1_000, 10))
                ),
                days,
                listOf(haiku, same),
                listOf(claude, other)
            )
        assertThat(s.rows.getValue(UsageGrouping.MODEL).map { it.subject }).containsExactly(
            UsageSubject.OfModel("claude", "claude-haiku-5-5", "Haiku", "Anthropic"),
            UsageSubject.OfModel(null, "claude-haiku-5-5", null, null),
            UsageSubject.OfModel("relay", "claude-haiku-5-5", "Haiku via relay", "Relay"),
            UsageSubject.OfModel("claude", "claude-old", null, "Anthropic")
        ).inOrder()
        assertThat(s.amount(UsageGrouping.PROVIDER) { it == UsageSubject.OfProvider(null, null) }.costUsd!!)
            .isWithin(1e-12).of(0.5)
        assertThat(s.total.unpriced).isEqualTo(1)
    }

    @Test
    fun `what caching saved counts recorded calls too and can be negative`() {
        val read =
            sum("claude-haiku-5-5", "claude", cost = 0.0175, long = true, tokens = TokenSums(120_000, 9, 100_000))
        assertThat(summary(read).savedByCachingUsd!!).isWithin(1e-12).of(0.045)
        val written = sum("claude-sonnet-5-5", "claude", cost = 0.1, tokens = TokenSums(1_000, 9, cacheWrite = 1_000))
        assertThat(summary(written).savedByCachingUsd!!).isWithin(1e-12).of(-0.0005)
        assertThat(summary(read, written).savedByCachingUsd!!).isWithin(1e-12).of(0.0445)
        // Without a price, or without the cache, there is nothing to say.
        val unpriced = sum("deepseek-v4-pro", "ds", tokens = TokenSums(1_000, 9, 900))
        assertThat(summary(unpriced, sum("claude-sonnet-5-5", "claude", cost = 1.0)).savedByCachingUsd).isNull()
    }

    @Test
    fun `without calls everything is empty`() {
        val s = summary()
        assertThat(s.total).isEqualTo(UsageAmount())
        assertThat(s.total.costUsd).isNull()
        assertThat(s.rows.values.flatten()).isEmpty()
        assertThat(s.bars.map { it.amount }.distinct()).containsExactly(UsageAmount())
    }

    private companion object {
        val LONG = LongPromptPrice(100_000, 5.0, 5.0)
    }
}
