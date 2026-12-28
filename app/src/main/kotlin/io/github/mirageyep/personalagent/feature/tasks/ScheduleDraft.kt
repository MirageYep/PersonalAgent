package io.github.mirageyep.personalagent.feature.tasks

import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * The schedule of a task in its editor. [Repeat.WEEKLY] stands for chosen [days]. What belongs to another kind stays,
 * so nothing is lost by looking around.
 */
data class ScheduleDraft(
    val repeat: Repeat = Repeat.DAILY,
    val days: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY),
    val monthDay: Int = 1,
    val time: LocalTime = LocalTime.of(8, 0)
) {
    /** Null while no day is chosen. */
    val recurrence: Recurrence?
        get() =
            when (repeat) {
                Repeat.DAILY -> Recurrence.daily(time)
                Repeat.WEEKDAYS -> Recurrence.Weekly(Repeat.workdays, time)
                Repeat.WEEKLY -> if (days.isEmpty()) null else Recurrence.Weekly(days, time)
                Repeat.MONTHLY -> Recurrence.Monthly(monthDay, time)
                Repeat.YEARLY -> null
            }

    fun toggle(day: DayOfWeek) = copy(days = if (day in days) days - day else days + day)

    companion object {
        /** What a task can choose from. */
        val KINDS = listOf(Repeat.DAILY, Repeat.WEEKDAYS, Repeat.WEEKLY, Repeat.MONTHLY)

        /** The start of a new task when [recurrence] is null, also for a schedule that this version cannot read. */
        fun of(recurrence: Recurrence?): ScheduleDraft = when (recurrence) {
            is Recurrence.Monthly ->
                ScheduleDraft(Repeat.MONTHLY, monthDay = recurrence.day, time = recurrence.time)

            is Recurrence.Weekly -> {
                val repeat = Repeat.of(recurrence) ?: Repeat.WEEKLY
                val draft = ScheduleDraft(repeat, time = recurrence.time)
                if (repeat == Repeat.DAILY) draft else draft.copy(days = recurrence.days)
            }

            is Recurrence.Yearly, null -> ScheduleDraft()
        }
    }
}
