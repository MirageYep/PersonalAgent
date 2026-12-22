package io.github.mirageyep.personalagent.domain.usage

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class UsageDaysTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val santiago = ZoneId.of("America/Santiago")

    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    private fun day(text: String) = LocalDate.parse(text)

    /** Every half hour of the stretches gets the day the zone's own rules give, and none is missing or doubled. */
    private fun assertDaysAreRight(days: UsageDays, zone: ZoneId) {
        days.stretches.zipWithNext { a, b -> assertThat(b.from).isEqualTo(a.until) }
        val end = days.last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertThat(days.stretches.first().from).isEqualTo(days.first.atStartOfDay(zone).toInstant().toEpochMilli())
        assertThat(days.stretches.last().until).isAtLeast(end)
        for (s in days.stretches) {
            for (at in s.from until minOf(s.until, end) step 1_800_000) {
                val counted = LocalDate.ofEpochDay((at + s.offsetMillis) / 86_400_000)
                assertWithMessage("$zone ${Instant.ofEpochMilli(at)}")
                    .that(counted).isEqualTo(Instant.ofEpochMilli(at).atZone(zone).toLocalDate())
            }
        }
    }

    @Test
    fun `this month is the calendar month in the zone, with the days to come`() {
        // 17:00 UTC on 30 November is 1:00 on 1 December in Shanghai.
        val days = UsageDays.of(UsageRange.MONTH, at("2026-11-30T17:00:00Z"), shanghai, firstCall = null)
        assertThat(days.first to days.last).isEqualTo(day("2026-12-01") to day("2026-12-31"))
        assertThat(days.today).isEqualTo(day("2026-12-01"))
        assertThat(days.bars).hasSize(31)
        assertThat(days.stretches)
            .containsExactly(UsageStretch(at("2026-11-30T16:00:00Z"), at("2026-12-31T16:00:00Z"), 28_800_000))
    }

    @Test
    fun `30 days are today and the 29 before, over the end of a month`() {
        val days = UsageDays.of(UsageRange.LAST_30_DAYS, at("2027-03-01T12:00:00Z"), shanghai, null)
        assertThat(days.bars.first() to days.bars.last()).isEqualTo(day("2027-01-31") to day("2027-03-01"))
        assertThat(days.bars).hasSize(30)
        assertDaysAreRight(days, shanghai)
    }

    @Test
    fun `days of 23 and 25 hours are one bar and two stretches`() {
        val spring = UsageDays.of(UsageRange.MONTH, at("2027-03-10T12:00:00Z"), berlin, null)
        assertThat(spring.stretches.map { it.offsetMillis }).containsExactly(3_600_000L, 7_200_000L).inOrder()
        assertThat(spring.stretches[1].from).isEqualTo(at("2027-03-28T01:00:00Z"))
        assertThat(spring.bars).hasSize(31)
        assertDaysAreRight(spring, berlin)
        val autumn = UsageDays.of(UsageRange.MONTH, at("2026-10-10T12:00:00Z"), berlin, null)
        assertThat(autumn.stretches).hasSize(2)
        assertDaysAreRight(autumn, berlin)
    }

    @Test
    fun `a day without midnight starts when the clock does`() {
        val days = UsageDays.of(UsageRange.MONTH, at("2026-09-20T12:00:00Z"), santiago, null)
        assertThat(day("2026-09-06").atStartOfDay(santiago).hour).isEqualTo(1)
        assertThat(days.stretches).hasSize(2)
        assertDaysAreRight(days, santiago)
        assertDaysAreRight(UsageDays.of(UsageRange.LAST_30_DAYS, at("2026-10-05T12:00:00Z"), santiago, null), santiago)
    }

    @Test
    fun `all time has a bar per month, the newest 36, and covers every call`() {
        val now = at("2026-12-22T12:00:00Z")
        val days = UsageDays.of(UsageRange.ALL, now, berlin, firstCall = at("2021-05-17T08:00:00Z"))
        assertThat(days.first).isEqualTo(day("2021-05-17"))
        assertThat(days.bars).hasSize(36)
        assertThat(days.bars.first() to days.bars.last()).isEqualTo(day("2024-01-01") to day("2026-12-01"))
        // Two changes of the clock in each of the five years, one of 2021's before the first call.
        assertThat(days.stretches).hasSize(12)
        assertThat(days.stretches.last().until).isEqualTo(Long.MAX_VALUE)
        assertDaysAreRight(days, berlin)
        assertThat(days.barOf(day("2026-10-25"))).isEqualTo(day("2026-10-01"))
    }

    @Test
    fun `all time without calls, or with one from the future, starts today`() {
        val now = at("2026-12-22T12:00:00Z")
        for (first in listOf(null, at("2030-01-01T00:00:00Z"))) {
            val days = UsageDays.of(UsageRange.ALL, now, shanghai, first)
            assertThat(days.first to days.last).isEqualTo(day("2026-12-22") to day("2026-12-22"))
            assertThat(days.bars).containsExactly(day("2026-12-01"))
            assertThat(days.stretches.single().until).isEqualTo(Long.MAX_VALUE)
        }
    }
}
