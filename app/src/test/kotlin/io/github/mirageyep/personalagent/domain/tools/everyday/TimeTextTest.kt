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
}
