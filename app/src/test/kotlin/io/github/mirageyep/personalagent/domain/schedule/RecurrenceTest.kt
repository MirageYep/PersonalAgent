package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.util.Locale
import org.junit.Test

class RecurrenceTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val weekdays = Recurrence.Weekly(DayOfWeek.entries.filter { it < DayOfWeek.SATURDAY }.toSet(), at("07:30"))

    private fun at(time: String) = LocalTime.parse(time)

    /** [local] is such as 2026-12-27T07:30. */
    private fun ZoneId.moment(local: String): Instant = java.time.LocalDateTime.parse(local).atZone(this).toInstant()

    /** The next [n] times after [from], as local text. */
    private fun Recurrence.times(from: String, zone: ZoneId, n: Int) =
        generateSequence(next(zone.moment(from), zone)) { next(it, zone) }
            .take(n).map { it.atZone(zone).toLocalDateTime().toString() }.toList()

    @Test
    fun `days of the week come on their days, at that time`() {
        // 2026-12-24 is a Thursday.
        assertThat(weekdays.times("2026-12-24T07:30", berlin, 3))
            .containsExactly("2026-12-25T07:30", "2026-12-28T07:30", "2026-12-29T07:30").inOrder()
        assertThat(weekdays.times("2026-12-24T07:29", berlin, 1)).containsExactly("2026-12-24T07:30")
        assertThat(Recurrence.daily(at("00:00")).times("2026-12-31T00:00", berlin, 2))
            .containsExactly("2027-01-01T00:00", "2027-01-02T00:00").inOrder()
    }

    @Test
    fun `a day of the month is the last one in shorter months`() {
        assertThat(Recurrence.Monthly(31, at("09:00")).times("2026-12-31T09:00", berlin, 4))
            .containsExactly("2027-01-31T09:00", "2027-02-28T09:00", "2027-03-31T09:00", "2027-04-30T09:00").inOrder()
        assertThat(Recurrence.Monthly(29, at("09:00")).times("2028-02-01T00:00", berlin, 2))
            .containsExactly("2028-02-29T09:00", "2028-03-29T09:00").inOrder()
    }

    @Test
    fun `29 February comes on the 28th in other years`() {
        assertThat(Recurrence.Yearly(MonthDay.of(2, 29), at("08:00")).times("2026-12-27T00:00", berlin, 3))
            .containsExactly("2027-02-28T08:00", "2028-02-29T08:00", "2029-02-28T08:00").inOrder()
        assertThat(Recurrence.Yearly(MonthDay.of(12, 27), at("08:00")).times("2026-12-27T08:00", berlin, 1))
            .containsExactly("2027-12-27T08:00")
    }

    @Test
    fun `when the clocks change, every date has one time`() {
        val early = Recurrence.daily(at("02:30"))
        // 02:30 does not exist on 28 March 2027 and comes twice on 25 October 2026.
        assertThat(early.times("2027-03-27T00:00", berlin, 3))
            .containsExactly("2027-03-27T02:30", "2027-03-28T03:30", "2027-03-29T02:30").inOrder()
        val october = generateSequence(early.next(berlin.moment("2026-10-24T12:00"), berlin)) { early.next(it, berlin) }
        assertThat(october.take(2).map(Instant::toString).toList())
            .containsExactly("2026-10-25T00:30:00Z", "2026-10-26T01:30:00Z").inOrder()

        // Lord Howe Island moves its clocks by 30 minutes: 02:00 becomes 02:30 on 4 October 2026.
        val lordHowe = ZoneId.of("Australia/Lord_Howe")
        assertThat(Recurrence.daily(at("02:10")).times("2026-10-03T03:00", lordHowe, 2))
            .containsExactly("2026-10-04T02:40", "2026-10-05T02:10").inOrder()
    }

    @Test
    fun `one date can be left out`() {
        val next = weekdays.next(berlin.moment("2026-12-28T00:00"), berlin, notOn = LocalDate.of(2026, 12, 28))
        assertThat(next).isEqualTo(berlin.moment("2026-12-29T07:30"))
    }

    @Test
    fun `the stored text keeps its form, whatever the language`() {
        val before = Locale.getDefault()
        try {
            for (locale in listOf(Locale.US, Locale.forLanguageTag("ar-EG-u-nu-arab"), Locale.CHINA)) {
                Locale.setDefault(locale)
                val stored =
                    mapOf(
                        weekdays to "weekly 12345 07:30",
                        Recurrence.daily(at("00:05")) to "weekly 1234567 00:05",
                        Recurrence.Monthly(31, at("23:59")) to "monthly 31 23:59",
                        Recurrence.Yearly(MonthDay.of(2, 29), at("08:00")) to "yearly 02-29 08:00"
                    )
                for ((recurrence, text) in stored) {
                    assertThat(recurrence.encode()).isEqualTo(text)
                    assertThat(Recurrence.parse(text)).isEqualTo(recurrence)
                }
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `an unknown text is no recurrence`() {
        val unknown =
            listOf(
                null, "", " ", "weekly", "weekly  07:30", "weekly 08 07:30", "weekly 1x 07:30", "weekly 12345 7:30",
                "weekly 12345 24:00", "weekly 12345 07:30 Europe/Berlin", "monthly 0 07:30", "monthly 32 07:30",
                "monthly x 07:30", "yearly 02-30 07:30", "yearly 2-3 07:30", "hourly 1 00:30"
            )
        for (text in unknown) assertWithMessage("$text").that(Recurrence.parse(text)).isNull()
    }
}
