package io.github.mirageyep.personalagent.domain.usage

import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSupport
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The calls as a table for spreadsheet apps, one line per call and nothing from the chats (PLAN §9.4.22). An empty cell
 * means unknown. What was recorded and what is only estimated at today's price have a column each.
 */
class UsageCsv(private val zone: ZoneId, models: List<ModelConfig>, providers: List<Provider>) {
    private val models = models.associateBy { it.providerId to it.modelId }
    private val providers = providers.associateBy { it.id }

    fun line(event: UsageEvent): String {
        val provider = providers[event.providerId]
        val usage = event.usage
        return line(
            listOf(
                DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                    Instant.ofEpochMilli(event.at).truncatedTo(ChronoUnit.SECONDS).atZone(zone)
                ),
                event.purpose.name.lowercase(),
                text(provider?.name),
                text(event.modelIdSnapshot),
                usage.inputTokens?.toString(),
                usage.outputTokens?.toString(),
                usage.cacheReadTokens?.toString(),
                usage.cacheWriteTokens?.toString(),
                usage.cacheWrite1hTokens?.toString(),
                usage.reasoningTokens?.toString(),
                usage.webSearchRequests?.toString(),
                event.costUsd?.let(::amount),
                if (event.costUsd == null) estimate(event, provider)?.let(::amount) else null
            )
        )
    }

    private fun estimate(event: UsageEvent, provider: Provider?): Double? = provider?.let {
        CostCalculator.cost(
            event.usage,
            models[event.providerId to event.modelIdSnapshot]?.pricing,
            WebSearchSupport.pricePerSearch(it),
            PromptCacheSupport.priceRule(it)
        )
    }

    companion object {
        private val COLUMNS =
            listOf(
                "time", "purpose", "provider", "model", "input_tokens", "output_tokens", "cache_read_tokens",
                "cache_write_tokens", "cache_write_1h_tokens", "reasoning_tokens", "web_searches", "cost_usd",
                "estimated_cost_usd"
            )

        /** The first line. Excel reads the file as UTF-8 only with a byte order mark. */
        val header: String = "\uFEFF" + line(COLUMNS)

        /** For [days], up to today. */
        fun fileName(days: UsageDays): String = "cupcake-usage-${days.first}-${minOf(days.last, days.today)}.csv"

        /** RFC 4180: commas, CRLF, and quotes around a cell that holds one of these or a quote. */
        private fun line(cells: List<String?>): String = cells.joinToString(",", postfix = "\r\n") { cell ->
            val text = cell.orEmpty()
            if (text.any { it in ",\"\r\n" }) "\"" + text.replace("\"", "\"\"") + "\"" else text
        }

        /** Names and ids come from outside: a spreadsheet must not take one for a formula and run it. */
        private fun text(value: String?): String? =
            if (value != null && value.firstOrNull() in FORMULA_STARTS) "'$value" else value

        private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')

        /** In full, without an exponent. */
        private fun amount(usd: Double): String = BigDecimal.valueOf(usd).stripTrailingZeros().toPlainString()
    }
}
