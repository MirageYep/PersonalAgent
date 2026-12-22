package io.github.mirageyep.personalagent.domain.usage

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.testing.UsageSamples
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.Instant
import java.time.ZoneId
import org.junit.Test

class UsageCsvTest {
    private val model = testModel("m1", "p1", "a-model", pricing = ModelPricing(1.0, 2.0))
    private val event =
        UsageEvent(
            id = "e",
            at = Instant.parse("2026-12-22T13:40:05.987Z").toEpochMilli(),
            purpose = UsagePurpose.CHAT,
            providerId = "p1",
            modelIdSnapshot = "a-model",
            conversationId = "secret-chat",
            usage = TokenUsage(6_000, 400, 4_000, 1_000, 90, webSearchRequests = 2, cacheWrite1hTokens = 600),
            costUsd = 0.0175
        )

    private fun csv(provider: String = "Anthropic", zone: String = "Asia/Shanghai") =
        UsageCsv(ZoneId.of(zone), listOf(model), listOf(testProvider("p1", provider)))

    private fun cells(line: String) = line.removeSuffix("\r\n").split(",")

    @Test
    fun `a line has every number of the call and nothing of the chat`() {
        assertThat(UsageCsv.header).isEqualTo(
            "\uFEFFtime,purpose,provider,model,input_tokens,output_tokens,cache_read_tokens,cache_write_tokens," +
                "cache_write_1h_tokens,reasoning_tokens,web_searches,cost_usd,estimated_cost_usd\r\n"
        )
        assertThat(csv().line(event))
            .isEqualTo("2026-12-22T21:40:05+08:00,chat,Anthropic,a-model,6000,400,4000,1000,600,90,2,0.0175,\r\n")
    }

    @Test
    fun `an unknown number is empty, and an estimate has its own column`() {
        val estimated = event.copy(usage = TokenUsage(1_000, 100), costUsd = null)
        assertThat(
            cells(csv().line(estimated)).drop(4)
        ).isEqualTo(listOf("1000", "100", "", "", "", "", "", "", "0.0012"))
        val silent = event.copy(usage = TokenUsage(), costUsd = null)
        assertThat(cells(csv().line(silent)).drop(4)).isEqualTo(List(9) { "" })
        val gone = estimated.copy(providerId = "deleted", modelIdSnapshot = null)
        assertThat(cells(csv().line(gone)))
            .isEqualTo(listOf("2026-12-22T21:40:05+08:00", "chat", "", "", "1000", "100") + List(7) { "" })
    }

    @Test
    fun `amounts are written in full`() {
        fun cost(usd: Double) = cells(csv().line(event.copy(costUsd = usd)))[11]
        assertThat(listOf(0.0, 0.00000012, 1.0E-9, 0.1, 100.0, 12_345_678.5).map(::cost))
            .containsExactly("0", "0.00000012", "0.000000001", "0.1", "100", "12345678.5").inOrder()
    }

    @Test
    fun `names with commas and quotes stay one cell, and none is run as a formula`() {
        fun provider(name: String) =
            csv(name).line(event).removePrefix("2026-12-22T21:40:05+08:00,chat,").substringBefore(",a-model")
        assertThat(provider("A, B")).isEqualTo("\"A, B\"")
        assertThat(provider("The \"best\"")).isEqualTo("\"The \"\"best\"\"\"")
        assertThat(provider("Two\nlines")).isEqualTo("\"Two\nlines\"")
        assertThat(provider("=1+1")).isEqualTo("'=1+1")
        assertThat(provider("=HYPERLINK(\"http://x\",\"y\")")).isEqualTo("\"'=HYPERLINK(\"\"http://x\"\",\"\"y\"\")\"")
        assertThat(provider("+1")).isEqualTo("'+1")
        assertThat(provider("-1")).isEqualTo("'-1")
        assertThat(provider("@SUM(1)")).isEqualTo("'@SUM(1)")
        assertThat(provider("\t=1")).isEqualTo("'\t=1")
        assertThat(provider("\r=1")).isEqualTo("\"'\r=1\"")
        // In the middle these are harmless.
        assertThat(provider("a-b=c+d@e")).isEqualTo("a-b=c+d@e")
        assertThat(cells(csv().line(event.copy(modelIdSnapshot = "@cf/meta")))[3]).isEqualTo("'@cf/meta")
    }

    @Test
    fun `times have the offset of their day`() {
        fun time(utc: String, zone: String) =
            cells(csv(zone = zone).line(event.copy(at = Instant.parse(utc).toEpochMilli())))[0]
        assertThat(time("2026-03-29T00:59:59Z", "Europe/Berlin")).isEqualTo("2026-03-29T01:59:59+01:00")
        assertThat(time("2026-03-29T01:00:00Z", "Europe/Berlin")).isEqualTo("2026-03-29T03:00:00+02:00")
        assertThat(time("2026-12-22T13:40:00Z", "UTC")).isEqualTo("2026-12-22T13:40:00Z")
        assertThat(time("2026-12-22T13:40:00Z", "Asia/Kolkata")).isEqualTo("2026-12-22T19:10:00+05:30")
    }

    @Test
    fun `the costs of all lines add up to the page's total`() {
        val flash = UsageSamples.models.last()
        val models = UsageSamples.models - flash + flash.copy(pricing = ModelPricing(0.15, 0.6, 0.003))
        val days = UsageDays.of(UsageRange.MONTH, UsageSamples.now, ZoneId.of("UTC"), null)
        val events = UsageSamples.month
        val csv = UsageCsv(ZoneId.of("UTC"), models, UsageSamples.providers)
        val lines = events.map { cells(csv.line(it)) }
        val total = UsageSummary.of(UsageSamples.sums(events), days, models, UsageSamples.providers).total
        assertThat(lines.sumOf { it[11].ifEmpty { "0" }.toDouble() }).isWithin(1e-9).of(total.recordedUsd)
        assertThat(lines.sumOf { it[12].ifEmpty { "0" }.toDouble() }).isWithin(1e-9).of(total.estimatedUsd)
        assertThat(lines.count { it[11].isEmpty() && it[12].isEmpty() }).isEqualTo(total.unknown)
        assertThat(total.estimatedUsd).isGreaterThan(0.0)
    }

    @Test
    fun `the file is named after its days, up to today`() {
        fun name(range: UsageRange, firstCall: String = "2026-06-14T08:00:00Z") = UsageCsv.fileName(
            UsageDays.of(range, UsageSamples.now, ZoneId.of("UTC"), Instant.parse(firstCall).toEpochMilli())
        )
        assertThat(name(UsageRange.MONTH)).isEqualTo("cupcake-usage-2026-12-01-2026-12-22.csv")
        assertThat(name(UsageRange.LAST_30_DAYS)).isEqualTo("cupcake-usage-2026-11-23-2026-12-22.csv")
        assertThat(name(UsageRange.ALL)).isEqualTo("cupcake-usage-2026-06-14-2026-12-22.csv")
    }
}
