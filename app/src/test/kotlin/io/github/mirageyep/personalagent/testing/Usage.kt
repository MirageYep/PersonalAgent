package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSupport
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.usage.UsageDays
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.domain.usage.UsageStretch
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import io.github.mirageyep.personalagent.domain.usage.UsageSummary
import io.github.mirageyep.personalagent.feature.usage.UsageReport
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** What the usage query must give, counted call by call. [longAbove]: the long-prompt limit of the call's model. */
fun countUsage(
    events: List<UsageEvent>,
    day: (Long) -> LocalDate,
    longAbove: (UsageEvent) -> Int? = { null }
): List<UsageSum> = events.groupBy { e ->
    val long = longAbove(e)?.let { (e.usage.inputTokens ?: 0) > it } ?: false
    UsageSum(
        day(e.at), e.purpose, e.providerId, e.modelIdSnapshot, e.costUsd != null, long, 0, 0, 0.0, TokenSums()
    )
}.map { (key, group) ->
    key.copy(
        calls = group.size,
        silent = group.count { it.usage.inputTokens == null && it.usage.outputTokens == null },
        costUsd = group.sumOf { it.costUsd ?: 0.0 },
        tokens = group.map { TokenSums.of(it.usage) }.reduce(TokenSums::plus)
    )
}

class MemUsage(vararg initial: UsageEvent, private val longAbove: (UsageEvent) -> Int? = { null }) : UsageRepository {
    val rows = MutableStateFlow(initial.toList())
    val events: List<UsageEvent> get() = rows.value

    override suspend fun record(event: UsageEvent) = rows.update { it + event }

    override fun observeFirst(): Flow<Long?> = rows.map { all -> all.minOfOrNull { it.at } }

    override fun observeSums(stretches: List<UsageStretch>): Flow<List<UsageSum>> = rows.map { all ->
        stretches.flatMap { s ->
            val zone = ZoneOffset.ofTotalSeconds((s.offsetMillis / 1_000).toInt())
            val part = all.filter { it.at >= s.from && it.at < s.until }
            countUsage(part, { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }, longAbove)
        }
    }

    override suspend fun page(from: Long, until: Long, after: UsageEvent?, limit: Int): List<UsageEvent> {
        val sorted = rows.value.filter { it.at in from..<until }.sortedWith(compareBy({ it.at }, { it.id }))
        val start = after?.let { a -> sorted.indexOfFirst { it.id == a.id } + 1 } ?: 0
        return sorted.drop(start).take(limit)
    }
}

/** A month of calls as the usage page shows them, priced by the app's own rules. */
object UsageSamples {
    val now: Long = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()

    private val claude = testProvider("claude", "Anthropic")
    private val openAi =
        testProvider("openai", "OpenAI")
            .copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "https://api.openai.com/v1")
    private val deepSeek =
        testProvider("ds", "DeepSeek").copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.deepseek.com")
    val providers = listOf(claude, openAi, deepSeek)

    private val sonnet =
        testModel("m1", "claude", "claude-sonnet-5-5", "Claude Sonnet 5.5", pricing = ModelPricing(2.0, 10.0, 0.1, 2.5))
    private val haiku =
        testModel(
            "m2",
            "claude",
            "claude-haiku-5-5",
            "Claude Haiku 5.5",
            pricing = ModelPricing(0.1, 0.5, 0.01, 0.125, LongPromptPrice(100_000, 5.0, 5.0))
        )
    private val sol =
        testModel("m3", "openai", "gpt-6.2-sol", "GPT-6.2 Sol", pricing = ModelPricing(2.0, 10.0, 0.1, 2.5))
    private val flash = testModel("m4", "ds", "deepseek-flash", "DeepSeek Flash", pricing = null)
    val models = listOf(sonnet, haiku, sol, flash)

    /** One call at noon of [day] in December, with the cost the app would record. */
    fun call(
        day: Int,
        model: ModelConfig = sonnet,
        usage: TokenUsage = TokenUsage(6_000, 400, cacheReadTokens = 4_000),
        purpose: UsagePurpose = UsagePurpose.CHAT,
        hour: Int = 9,
        cost: Double? =
            CostCalculator.cost(usage, model.pricing, 0.01, PromptCacheSupport.priceRule(provider(model)))
    ) = UsageEvent(
        id = "$day-$hour-${model.id}-$purpose",
        at = Instant.parse("2026-12-%02dT%02d:00:00Z".format(day, hour)).toEpochMilli(),
        purpose = purpose,
        providerId = model.providerId,
        modelIdSnapshot = model.modelId,
        conversationId = null,
        usage = usage,
        costUsd = cost
    )

    private fun provider(model: ModelConfig) = providers.single { it.id == model.providerId }

    /** Chats on most days, titles by Haiku, DeepSeek without a price, one stopped reply. */
    val month: List<UsageEvent> =
        (1..22).filter { it !in setOf(5, 6, 13) }.flatMap { day ->
            val size = 2_000 * (1 + day * 7 % 11)
            listOfNotNull(
                call(
                    day,
                    usage = TokenUsage(6 * size, 300 + 40 * day, 4 * size, size, 90, webSearchRequests = day % 3)
                ),
                call(day, haiku, TokenUsage(900, 12), UsagePurpose.TITLE),
                call(day, haiku, TokenUsage(4_000, 150), UsagePurpose.MEMORY, hour = 10).takeIf { day % 2 == 0 },
                call(day, sol, TokenUsage(3 * size, 700, 2 * size, 0), hour = 15).takeIf { day % 4 == 0 },
                call(day, flash, TokenUsage(20_000, 900), hour = 18).takeIf { day > 19 }
            )
        } + call(22, sol, TokenUsage(), hour = 11, cost = null)

    fun report(events: List<UsageEvent>, range: UsageRange = UsageRange.MONTH): UsageReport {
        val days = UsageDays.of(range, now, ZoneOffset.UTC, events.minOfOrNull { it.at })
        val within = events.filter { it.at >= days.from && it.at < days.until }
        return UsageReport(range, days, UsageSummary.of(sums(within), days, models, providers))
    }

    fun sums(events: List<UsageEvent>): List<UsageSum> =
        countUsage(events, { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }) { e ->
            models.single { it.modelId == e.modelIdSnapshot }.pricing?.longPrompt?.aboveTokens
        }
}
