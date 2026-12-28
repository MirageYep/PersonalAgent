package io.github.mirageyep.personalagent.feature.checkins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.TimeRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberNotificationPermissionRequest
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.schedule.QuietHours
import io.github.mirageyep.personalagent.feature.tasks.scheduleText
import java.time.LocalTime

/** Everything the page can ask for. Defaults do nothing, which keeps previews and tests short. */
class CheckInsActions(
    val onBack: () -> Unit = {},
    val onCheckIn: (Boolean) -> Unit = {},
    val onCheckInTime: (LocalTime) -> Unit = {},
    val onReflection: () -> Unit = {},
    val onQuiet: (QuietHours) -> Unit = {},
    val onAllowNotifications: () -> Unit = {}
)

@Composable
fun CheckInsRoute(onBack: () -> Unit, onEditTask: (String) -> Unit, viewModel: CheckInsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val allow = rememberNotificationPermissionRequest { viewModel.refreshNotifications() }
    val ask = rememberNotificationPermissionRequest(settings = false) { viewModel.refreshNotifications() }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotifications()
        onPauseOrDispose {}
    }
    CheckInsScreen(
        state,
        CheckInsActions(
            onBack = onBack,
            onCheckIn = { on ->
                viewModel.setCheckIn(on)
                if (on && !state.notificationsOn) ask()
            },
            onCheckInTime = viewModel::setCheckInTime,
            onReflection = { onEditTask(ScheduledTask.REFLECTION_ID) },
            onQuiet = viewModel::setQuiet,
            onAllowNotifications = allow
        )
    )
}

/** What Cupcake does by itself for the user, and when it stays quiet (PLAN §9.5.2). */
@Composable
fun CheckInsScreen(state: CheckInsState, actions: CheckInsActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.checkins_title), onBack = actions.onBack) }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.checkin_title),
                    checked = state.checkIn,
                    onChange = actions.onCheckIn,
                    supporting = stringResource(R.string.checkin_about)
                )
                if (state.checkIn) {
                    TimeRow(stringResource(R.string.task_time), state.checkInAt, actions.onCheckInTime)
                    if (!state.notificationsOn) {
                        ListRow(
                            title = stringResource(R.string.notifications_off),
                            supporting = stringResource(R.string.notifications_allow),
                            leadingIcon = R.drawable.ic_notifications,
                            trailing = { Chevron() },
                            onClick = actions.onAllowNotifications
                        )
                    }
                }
            }
            if (state.checkIn && state.checkInAt in state.quiet) About(stringResource(R.string.checkin_quiet))
            RowGroup {
                ListRow(
                    title = stringResource(R.string.reflection_title),
                    supporting =
                        state.reflection?.let { reflectionText(it) } ?: stringResource(R.string.reflection_about),
                    trailing = { Chevron() },
                    onClick = actions.onReflection
                )
            }
            RowGroup(title = stringResource(R.string.quiet_title)) {
                val quiet = state.quiet
                TimeRow(stringResource(R.string.quiet_from), quiet.from, { actions.onQuiet(quiet.copy(from = it)) })
                TimeRow(stringResource(R.string.quiet_to), quiet.to, { actions.onQuiet(quiet.copy(to = it)) })
            }
            About(stringResource(R.string.quiet_about))
        }
    }
}

@Composable
private fun About(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = Spacing.l)
)

/** When it comes, or that it is paused. */
@Composable
private fun reflectionText(task: ScheduledTask): String {
    val paused = stringResource(R.string.task_paused)
    val schedule = task.recurrence?.let { scheduleText(it) } ?: return paused
    return if (task.enabled) schedule else "$schedule · $paused"
}
