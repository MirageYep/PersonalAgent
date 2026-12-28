package io.github.mirageyep.personalagent.feature.tasks

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.Locale
import org.junit.Test

class ScheduleDraftTest {
    @Test
    fun `a schedule comes back from the editor as it was`() {
        val schedules =
            mapOf(
                "weekly 1234567 07:30" to Repeat.DAILY,
                "weekly 12345 07:30" to Repeat.WEEKDAYS,
                "weekly 7 18:00" to Repeat.WEEKLY,
                "weekly 135 23:59" to Repeat.WEEKLY,
                "monthly 31 00:00" to Repeat.MONTHLY
            )
        for ((text, kind) in schedules) {
            val draft = ScheduleDraft.of(Recurrence.parse(text))
            assertWithMessage(text).that(draft.repeat).isEqualTo(kind)
            assertWithMessage(text).that(draft.recurrence?.encode()).isEqualTo(text)
        }
    }

    @Test
    fun `a schedule that cannot be read starts like that of a new task`() {
        assertThat(ScheduleDraft.of(Recurrence.parse("hourly 1 07:30"))).isEqualTo(ScheduleDraft())
        assertThat(ScheduleDraft().recurrence).isEqualTo(Recurrence.daily(LocalTime.of(8, 0)))
    }

    @Test
    fun `days stay while another kind is looked at, and none is no schedule`() {
        val days = ScheduleDraft.of(Recurrence.parse("weekly 24 07:30"))
        val back = days.copy(repeat = Repeat.MONTHLY).copy(repeat = Repeat.WEEKLY)
        assertThat(back.recurrence).isEqualTo(days.recurrence)
        val none = days.toggle(DayOfWeek.TUESDAY).toggle(DayOfWeek.THURSDAY)
        assertThat(none.recurrence).isNull()
        assertThat(none.toggle(DayOfWeek.SUNDAY).recurrence?.encode()).isEqualTo("weekly 7 07:30")
        // Monday to Friday, one by one, is the same schedule as the one with that name.
        val all = Repeat.workdays.fold(none) { draft, day -> draft.toggle(day) }
        assertThat(all.recurrence).isEqualTo(ScheduleDraft(Repeat.WEEKDAYS, time = none.time).recurrence)
    }

    @Test
    fun `a week starts where the reader's does`() {
        assertThat(weekFrom(Locale.US).first()).isEqualTo(DayOfWeek.SUNDAY)
        assertThat(weekFrom(Locale.GERMANY)).isEqualTo(DayOfWeek.entries)
        assertThat(weekFrom(Locale.US)).containsExactlyElementsIn(DayOfWeek.entries)
    }
}
