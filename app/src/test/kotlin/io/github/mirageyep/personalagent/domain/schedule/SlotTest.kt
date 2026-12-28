package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Test

/** What a schedule asks for, whatever happened to the phone, its clock and its zone (PLAN §9.5.2). */
class SlotTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val losAngeles = ZoneId.of("America/Los_Angeles")
    private val daily = Recurrence.daily(LocalTime.of(7, 30))

    private fun ZoneId.at(local: String): Instant = LocalDateTime.parse(local).atZone(this).toInstant()

    private fun day(text: String) = LocalDate.parse(text)

    /** Times are local ones in [zone]. */
    private fun Recurrence.slot(since: String, lastDay: String?, now: String, zone: ZoneId = berlin) =
        slot(zone.at(since), lastDay?.let(::day), zone.at(now), zone)

    private fun wait(local: String, zone: ZoneId = berlin) = Slot.Wait(zone.at(local))

    private fun due(local: String, zone: ZoneId = berlin) = Slot.Due(day(local.substringBefore('T')), zone.at(local))

    private fun missed(next: String, zone: ZoneId = berlin) = Slot.Missed(zone.at(next))

    @Test
    fun `it waits for its time, is due from then on, and waits for the next one after a run`() {
        assertThat(daily.slot("2026-12-27T06:00", null, "2026-12-27T07:29:59")).isEqualTo(wait("2026-12-27T07:30"))
        assertThat(daily.slot("2026-12-27T06:00", null, "2026-12-27T07:30")).isEqualTo(due("2026-12-27T07:30"))
        assertThat(daily.slot("2026-12-27T07:30:01", "2026-12-27", "2026-12-27T07:31"))
            .isEqualTo(wait("2026-12-28T07:30"))
        // Made or changed after today's time.
        assertThat(daily.slot("2026-12-27T07:30", null, "2026-12-27T07:30:20")).isEqualTo(wait("2026-12-28T07:30"))
    }

    @Test
    fun `late is fine up to a quarter of the time to the next one, and a day at most`() {
        assertThat(daily.slot("2026-12-26T08:00", "2026-12-26", "2026-12-27T13:30")).isEqualTo(due("2026-12-27T07:30"))
        assertThat(daily.slot("2026-12-26T08:00", "2026-12-26", "2026-12-27T13:30:01"))
            .isEqualTo(missed("2026-12-28T07:30"))

        // Fridays wait for Monday: 18 hours.
        val weekdays = Recurrence.Weekly(DayOfWeek.entries.filter { it < DayOfWeek.SATURDAY }.toSet(), daily.time)
        assertThat(weekdays.slot("2026-12-24T08:00", "2026-12-24", "2026-12-26T01:30"))
            .isEqualTo(due("2026-12-25T07:30"))
        assertThat(weekdays.slot("2026-12-24T08:00", "2026-12-24", "2026-12-26T01:31"))
            .isEqualTo(missed("2026-12-28T07:30"))

        val monthly = Recurrence.Monthly(31, daily.time)
        assertThat(monthly.slot("2026-12-01T00:00", null, "2027-01-01T07:30")).isEqualTo(due("2026-12-31T07:30"))
        assertThat(monthly.slot("2026-12-01T00:00", null, "2027-01-01T07:31")).isEqualTo(missed("2027-01-31T07:30"))
    }

    @Test
    fun `after a week with the phone off only the newest time counts`() {
        assertThat(daily.slot("2026-12-20T08:00", "2026-12-20", "2026-12-27T09:00")).isEqualTo(due("2026-12-27T07:30"))
        assertThat(daily.slot("2026-12-20T08:00", "2026-12-20", "2026-12-27T06:00"))
            .isEqualTo(missed("2026-12-27T07:30"))
    }

    @Test
    fun `no date gets a second run when the clock is set back or doubles its time`() {
        assertThat(daily.slot("2026-12-27T06:00", "2026-12-27", "2026-12-27T07:30:10"))
            .isEqualTo(wait("2026-12-28T07:30"))
        // 02:30 comes twice on 25 October 2026. The run was at the first one, 00:30 UTC.
        val early = Recurrence.daily(LocalTime.of(2, 30))
        val first = Instant.parse("2026-10-25T00:30:00Z")
        val again = first.plusSeconds(3_600)
        assertThat(early.slot(first, day("2026-10-25"), again, berlin)).isEqualTo(wait("2026-10-26T02:30"))
        assertThat(early.slot(first.minusSeconds(1), null, first, berlin))
            .isEqualTo(Slot.Due(day("2026-10-25"), first))
        // And it does not exist on 28 March 2027.
        assertThat(early.slot("2027-03-27T12:00", "2027-03-27", "2027-03-28T03:30"))
            .isEqualTo(Slot.Due(day("2027-03-28"), berlin.at("2027-03-28T03:30")))
    }

    @Test
    fun `after a flight it comes at the time there, and never twice for one date`() {
        // It ran in Tokyo on the 27th. In Los Angeles it is still the 26th, whose time has long passed.
        val ran = tokyo.at("2026-12-27T07:30:05")
        val landed = losAngeles.at("2026-12-26T20:00")
        assertThat(daily.slot(ran, day("2026-12-27"), landed, losAngeles))
            .isEqualTo(wait("2026-12-28T07:30", losAngeles))
        // The other way the 27th is hours old on arrival. An hour is made up for, twelve are not.
        val before = losAngeles.at("2026-12-26T07:30:05")
        assertThat(daily.slot(before, day("2026-12-26"), tokyo.at("2026-12-27T08:30"), tokyo))
            .isEqualTo(due("2026-12-27T07:30", tokyo))
        assertThat(daily.slot(before, day("2026-12-26"), tokyo.at("2026-12-27T20:00"), tokyo))
            .isEqualTo(missed("2026-12-28T07:30", tokyo))
    }

    @Test
    fun `asked every half hour for five weeks, it is due once for each of its dates`() {
        val sundays = Recurrence.Weekly(setOf(DayOfWeek.SUNDAY), LocalTime.of(2, 30))
        val schedules = listOf(daily, sundays, Recurrence.Monthly(31, daily.time))
        for (schedule in schedules) {
            for (zone in listOf(berlin, ZoneId.of("Australia/Lord_Howe"), losAngeles)) {
                val start = zone.at("2027-03-01T00:00")
                val end = zone.at("2027-04-05T00:00")
                var since = start
                var lastDay: LocalDate? = null
                val ran = mutableListOf<LocalDate>()
                var now = start
                while (now < end) {
                    (schedule.slot(since, lastDay, now, zone) as? Slot.Due)?.let {
                        ran += it.day
                        since = now
                        lastDay = it.day
                    }
                    now = now.plusSeconds(1_800)
                }
                val expected =
                    generateSequence(day("2027-03-01")) { it.plusDays(1) }
                        .takeWhile { it < day("2027-04-05") }.filter(schedule::isOn).toList()
                assertWithMessage("${schedule.encode()} in $zone").that(ran).isEqualTo(expected)
            }
        }
    }
}
