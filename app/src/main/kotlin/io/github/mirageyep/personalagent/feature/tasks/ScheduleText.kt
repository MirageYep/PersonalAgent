package io.github.mirageyep.personalagent.feature.tasks

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.timeText
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** How often something comes back, next to its next time: "Every week". Chosen days are named: "Mon, Wed, Fri". */
@Composable
fun repeatText(recurrence: Recurrence): String = when (val repeat = Repeat.of(recurrence)) {
    null -> {
        val locale = LocalConfiguration.current.locales[0]
        (recurrence as Recurrence.Weekly).days.sorted().joinToString { dayName(it, locale) }
    }

    else -> stringResource(repeat.label())
}

/** When a task runs: "Every day at 07:30", "Sunday at 18:00", "On day 31 of the month at 08:00". */
@Composable
fun scheduleText(recurrence: Recurrence): String {
    val locale = LocalConfiguration.current.locales[0]
    val days =
        when {
            recurrence is Recurrence.Monthly -> stringResource(R.string.schedule_month_day, recurrence.day)

            recurrence is Recurrence.Weekly && recurrence.days.size == 1 ->
                recurrence.days.single().getDisplayName(TextStyle.FULL_STANDALONE, locale)

            else -> repeatText(recurrence)
        }
    return stringResource(R.string.schedule_at, days, timeText(recurrence.time))
}

internal fun Repeat.label(): Int = when (this) {
    Repeat.DAILY -> R.string.repeat_daily
    Repeat.WEEKDAYS -> R.string.repeat_weekdays
    Repeat.WEEKLY -> R.string.repeat_weekly
    Repeat.MONTHLY -> R.string.repeat_monthly
    Repeat.YEARLY -> R.string.repeat_yearly
}

/** "Mon". */
internal fun dayName(day: DayOfWeek, locale: Locale): String = day.getDisplayName(TextStyle.SHORT_STANDALONE, locale)

/** The seven days, from the one that a week starts with where the user lives. */
internal fun weekFrom(locale: Locale): List<DayOfWeek> {
    val first = WeekFields.of(locale).firstDayOfWeek
    return List(DayOfWeek.entries.size) { first.plus(it.toLong()) }
}
