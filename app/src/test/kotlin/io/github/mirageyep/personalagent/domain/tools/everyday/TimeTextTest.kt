package io.github.mirageyep.personalagent.domain.tools.everyday

import com.google.common.truth.Truth.assertThat
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Test

class TimeTextTest {
    private fun at(text: String) = ZonedDateTime.parse(text).toInstant().toEpochMilli()

    @Test
    fun `get_time gives the local time with weekday and offset, then UTC`() {
        val millis = at("2026-12-19T06:05:12.987Z")
        assertThat(TimeText.now(millis, ZoneId.of("Asia/Shanghai")))
            .isEqualTo(
                "2026-12-19T14:05:12+08:00\n" +
                    "Saturday, 19 December 2026, 14:05:12 in Asia/Shanghai (UTC+08:00)\n" +
                    "UTC: 2026-12-19T06:05:12Z"
            )
        assertThat(TimeText.now(millis, ZoneId.of("UTC")).lines()[1])
            .isEqualTo("Saturday, 19 December 2026, 06:05:12 in UTC (UTC+00:00)")
    }

    @Test
    fun `daylight saving time and half-hour offsets are shown as they are`() {
        val summer = at("2026-07-01T12:00:00Z")
        val winter = at("2026-01-15T12:00:00Z")
        val berlin = ZoneId.of("Europe/Berlin")
        assertThat(TimeText.now(summer, berlin).lines()[0]).isEqualTo("2026-07-01T14:00:00+02:00")
        assertThat(TimeText.now(winter, berlin).lines()[0]).isEqualTo("2026-01-15T13:00:00+01:00")
        assertThat(TimeText.now(winter, ZoneId.of("America/St_Johns")).lines()[1]).endsWith("(UTC-03:30)")
        assertThat(TimeText.utcOffset(ZoneOffset.ofHoursMinutes(5, 45))).isEqualTo("UTC+05:45")
    }

    @Test
    fun `note dates are short and in the user's zone`() {
        assertThat(TimeText.shortDateTime(at("2026-11-02T01:14:00Z"), ZoneId.of("Asia/Shanghai")))
            .isEqualTo("2026-11-02 09:14")
    }

    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun `due times are local unless they carry Z or an offset`() {
        assertThat(
            TimeText.parseDue("2026-12-24T18:00", shanghai)
        ).isEqualTo(ZonedDateTime.parse("2026-12-24T10:00:00Z").toInstant())
        assertThat(TimeText.parseDue("2026-12-24 18:00:30", shanghai))
            .isEqualTo(ZonedDateTime.parse("2026-12-24T10:00:30Z").toInstant())
        assertThat(
            TimeText.parseDue("2026-12-24T18:00Z", shanghai)
        ).isEqualTo(ZonedDateTime.parse("2026-12-24T18:00:00Z").toInstant())
        assertThat(TimeText.parseDue("2026-12-24T18:00+01:00", shanghai))
            .isEqualTo(ZonedDateTime.parse("2026-12-24T17:00:00Z").toInstant())
        assertThat(TimeText.parseDue("2026-12-24T18:00-0330", shanghai))
            .isEqualTo(ZonedDateTime.parse("2026-12-24T21:30:00Z").toInstant())
        for (bad in listOf("tomorrow at 6", "2026-12-24", "18:00", "2026-13-01T10:00", "2026-12-24T25:00", "")) {
            assertThat(TimeText.parseDue(bad, shanghai)).isNull()
        }
    }

    @Test
    fun `a time in a daylight saving gap moves forward, an overlap takes the earlier offset`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 2026-03-29 02:30 does not exist in Berlin; it becomes 03:30 CEST.
        assertThat(
            TimeText.parseDue("2026-03-29T02:30", berlin)
        ).isEqualTo(ZonedDateTime.parse("2026-03-29T01:30:00Z").toInstant())
        // 2026-10-25 02:30 happens twice; the first one (CEST) is used.
        assertThat(
            TimeText.parseDue("2026-10-25T02:30", berlin)
        ).isEqualTo(ZonedDateTime.parse("2026-10-25T00:30:00Z").toInstant())
    }

    @Test
    fun `relative times and due dates read naturally`() {
        val minute = 60_000L
        assertThat(TimeText.relative(0, 1_000)).isEqualTo("in 1 minute")
        assertThat(TimeText.relative(0, 59 * minute)).isEqualTo("in 59 minutes")
        assertThat(TimeText.relative(0, 60 * minute)).isEqualTo("in 1 hour")
        assertThat(TimeText.relative(0, 130 * minute)).isEqualTo("in 2 hours 10 minutes")
        assertThat(TimeText.relative(0, (5 * 24 * 60 + 3 * 60 + 20) * minute)).isEqualTo("in 5 days 3 hours")
        assertThat(TimeText.relative(0, 24 * 60 * minute)).isEqualTo("in 1 day")
        val due = ZonedDateTime.parse("2026-12-24T10:00:00Z").toInstant().toEpochMilli()
        assertThat(TimeText.due(due, shanghai)).isEqualTo("Thursday, 24 December 2026 at 18:00")
        assertThat(TimeText.weekdayTime(due, shanghai)).isEqualTo("Thursday 18:00")
    }
}
