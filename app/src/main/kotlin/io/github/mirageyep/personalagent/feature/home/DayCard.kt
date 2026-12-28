package io.github.mirageyep.personalagent.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.clockTime
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import io.github.mirageyep.personalagent.domain.today.Moment
import java.time.Instant

/** What today holds (PLAN §9.5.3). */
@Composable
internal fun DayCard(
    day: DayList?,
    brief: BriefUi?,
    moments: List<Moment>,
    actions: TodayActions,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(bottom = Spacing.s)) {
            Row(Modifier.padding(start = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (day != null) R.string.day_title else R.string.moments_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                if (day != null && brief != null) {
                    IconButton(onClick = actions.onRewriteDay, enabled = !brief.writing) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            contentDescription = stringResource(R.string.brief_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = actions.onCloseDay) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.day_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (day != null) Today(day, brief, actions)
            if (day != null && moments.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s))
                Text(
                    stringResource(R.string.moments_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = Spacing.l).semantics { heading() }
                )
            }
            moments.forEach { Past(it, actions) }
        }
    }
}

@Composable
private fun Today(day: DayList, brief: BriefUi?, actions: TodayActions) {
    val reminders = day.lines.filterIsInstance<DayLine.Due>()
    reminders.forEach { Due(it, time(it.at, day), actions.onOpenTasks) }
    if (day.more > 0) {
        Line(
            null,
            pluralStringResource(R.plurals.day_more, day.more, day.more),
            onClick = actions.onOpenTasks,
            quiet = true
        )
    }
    day.lines.forEach { line ->
        when (line) {
            is DayLine.Due -> Unit

            is DayLine.Result ->
                if (line.failed) {
                    Line(
                        R.drawable.ic_error,
                        stringResource(R.string.notify_task_failed, line.name),
                        onClick = { actions.onOpenResult(line) }
                    )
                } else {
                    Line(
                        R.drawable.ic_check_circle,
                        line.name,
                        stringResource(R.string.day_result, time(line.at, day)),
                        onClick = { actions.onOpenResult(line) }
                    )
                }

            is DayLine.Goal ->
                Line(
                    R.drawable.ic_star,
                    line.text,
                    stringResource(R.string.memory_type_goal),
                    onClick = actions.onOpenMemory
                )
        }
    }
    if (brief != null) Sentences(brief, actions.onRewriteDay)
}

@Composable
private fun Past(moment: Moment, actions: TodayActions) = Row(verticalAlignment = Alignment.CenterVertically) {
    val ago =
        if (moment.years > 0) {
            pluralStringResource(R.plurals.moment_years, moment.years, moment.years)
        } else {
            pluralStringResource(R.plurals.moment_months, moment.months, moment.months)
        }
    Box(Modifier.weight(1f)) {
        Line(R.drawable.ic_history, moment.text.replace('\n', ' '), ago, onClick = { actions.onOpenMoment(moment) })
    }
    IconButton(onClick = { actions.onHideMoment(moment) }) {
        Icon(
            painterResource(R.drawable.ic_visibility_off),
            contentDescription = stringResource(R.string.moment_hide),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** Below the list, which says what is certain. */
@Composable
private fun Sentences(brief: BriefUi, onRewrite: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        brief.writing -> {
            val writing = stringResource(R.string.brief_writing)
            Column(
                modifier.semantics { contentDescription = writing },
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                for (width in listOf(1f, 0.7f)) {
                    Box(
                        Modifier
                            .fillMaxWidth(width)
                            .height(12.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
                    )
                }
            }
        }

        brief.failed ->
            Text(
                stringResource(R.string.brief_failed),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                modifier = Modifier.clickable(onClick = onRewrite).then(modifier)
            )

        brief.text != null -> Text(brief.text, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
    }
}

@Composable
private fun Due(line: DayLine.Due, time: String, onClick: () -> Unit) = Line(
    R.drawable.ic_alarm,
    line.text,
    if (line.missed) stringResource(R.string.reminder_missed) + " · " + time else time,
    onClick
)

@Composable
private fun time(at: Long, day: DayList): String =
    clockTime(LocalContext.current, Instant.ofEpochMilli(at).atZone(day.zone).toLocalTime())

@Composable
private fun Line(
    @DrawableRes icon: Int?,
    text: String,
    supporting: String? = null,
    onClick: () -> Unit,
    quiet: Boolean = false
) = Row(
    Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .heightIn(min = 48.dp)
        .padding(horizontal = Spacing.l, vertical = Spacing.xs),
    verticalAlignment = Alignment.CenterVertically
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (icon != null) {
        Icon(painterResource(icon), null, Modifier.padding(end = Spacing.m).size(20.dp), tint = muted)
    }
    Column(Modifier.weight(1f).padding(start = if (icon == null) 20.dp + Spacing.m else 0.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (quiet) muted else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}
