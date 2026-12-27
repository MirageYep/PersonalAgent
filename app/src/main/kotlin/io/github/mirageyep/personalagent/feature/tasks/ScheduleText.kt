package io.github.mirageyep.personalagent.feature.tasks

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** How often something comes back, next to its next time: "Every week". Chosen days are named: "Mon, Wed, Fri". */
@Composable
fun repeatText(recurrence: Recurrence): String = when (val repeat = Repeat.of(recurrence)) {
    null -> dayNames((recurrence as Recurrence.Weekly).days, LocalConfiguration.current.locales[0])
    else -> stringResource(repeat.label())
}

internal fun Repeat.label(): Int = when (this) {
    Repeat.DAILY -> R.string.repeat_daily
    Repeat.WEEKDAYS -> R.string.repeat_weekdays
    Repeat.WEEKLY -> R.string.repeat_weekly
    Repeat.MONTHLY -> R.string.repeat_monthly
    Repeat.YEARLY -> R.string.repeat_yearly
}

private fun dayNames(days: Set<DayOfWeek>, locale: Locale): String =
    days.sorted().joinToString { it.getDisplayName(TextStyle.SHORT_STANDALONE, locale) }
