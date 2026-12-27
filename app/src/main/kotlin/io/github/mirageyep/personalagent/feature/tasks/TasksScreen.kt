package io.github.mirageyep.personalagent.feature.tasks

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberNotificationPermissionRequest
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.feature.chat.reminderTime
import io.github.mirageyep.personalagent.feature.chat.toolIcon
import io.github.mirageyep.personalagent.feature.chat.toolLabel

@Composable
fun TasksRoute(onOpenChat: (String) -> Unit, onBack: () -> Unit, viewModel: TasksViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val allow = rememberNotificationPermissionRequest { viewModel.refreshNotifications() }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotifications()
        onPauseOrDispose {}
    }
    TasksScreen(
        state,
        onOpenChat,
        onBack = onBack,
        onCancelReminder = viewModel::cancelReminder,
        onDismissReminder = viewModel::dismissReminder,
        onAllowNotifications = allow
    )
}

/**
 * Reminders, chats in terminal mode, and any chat that waits for you: whether each is done, waits or still runs, and
 * its latest calls. It covers Home, which a swipe toward the end, Back or [onBack] brings back.
 */
@Composable
fun TasksScreen(
    state: TasksUiState,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onCancelReminder: (String) -> Unit = {},
    onDismissReminder: (String) -> Unit = {},
    onAllowNotifications: () -> Unit = {}
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.tasks_title), onBack = onBack) }
    ) { padding ->
        when {
            state.loading -> Unit

            state.tasks.isEmpty() && state.reminders.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = R.drawable.ic_terminal,
                        title = stringResource(R.string.tasks_empty_title),
                        body = stringResource(R.string.tasks_empty_body)
                    )
                }

            else -> {
                val row = Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(horizontal = Spacing.screenCompact, vertical = Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.reminders.isNotEmpty()) {
                        item(key = "reminders") { SectionHeader(stringResource(R.string.tasks_reminders), row) }
                        if (!state.notificationsOn) {
                            item(key = "notifications-off") { NotificationsBanner(onAllowNotifications, row) }
                        }
                        items(state.reminders, key = { "r:" + it.id }) { reminder ->
                            ReminderRow(
                                reminder,
                                onOpen = onOpen,
                                onCancel = { onCancelReminder(reminder.id) },
                                onDismiss = { onDismissReminder(reminder.id) },
                                modifier = row.animateItem()
                            )
                        }
                        if (state.tasks.isNotEmpty()) {
                            item(key = "chats") { SectionHeader(stringResource(R.string.tasks_chats), row) }
                        }
                    }
                    items(state.tasks, key = { it.id }) { task ->
                        TaskCard(task, { onOpen(task.id) }, row.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationsBanner(onAllow: () -> Unit, modifier: Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.s, bottom = Spacing.s)
        ) {
            Text(
                stringResource(R.string.tasks_notifications_off),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAllow) { Text(stringResource(R.string.notifications_allow)) }
        }
    }
}

/** A reminder: its text, when it is due, and Cancel; a missed one says so and can be dismissed. */
@Composable
private fun ReminderRow(
    reminder: ReminderRowUi,
    onOpen: (String) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier
) {
    Surface(
        onClick = { reminder.conversationId?.let(onOpen) },
        enabled = reminder.conversationId != null,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.xs, top = Spacing.s, bottom = Spacing.s)
        ) {
            Icon(
                painterResource(R.drawable.ic_alarm),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    reminder.text,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(
                        reminderTime(reminder.dueAt, reminder.zoneId),
                        relativeSoon(reminder.dueAt).takeIf { !reminder.missed },
                        reminder.repeat?.let { repeatText(it) }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (reminder.missed) {
                StatusPill(Status.Warning, stringResource(R.string.reminder_missed))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.reminder_dismiss)) }
            } else {
                IconButton(onClick = onCancel) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.reminder_cancel)
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCard(task: TaskUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Text(
                    task.title ?: stringResource(R.string.thread_untitled),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                TaskStatePill(task.state)
            }
            Text(
                listOf(
                    if (task.terminal) {
                        task.folder
                    } else {
                        stringResource(
                            R.string.tasks_waiting_tool,
                            stringResource(toolLabel(task.activeTool.orEmpty()))
                        )
                    },
                    pluralStringResource(R.plurals.tasks_steps, task.steps, task.steps),
                    DateUtils.getRelativeTimeSpanString(context, task.activeAt).toString()
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (task.recent.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    task.recent.forEach { CommandLine(it) }
                }
            }
        }
    }
}

@Composable
private fun TaskStatePill(state: TaskState) {
    val (status, text) =
        when (state) {
            TaskState.RUNNING -> Status.Neutral to R.string.tasks_state_running
            TaskState.WAITING -> Status.Warning to R.string.tasks_state_waiting
            TaskState.DONE -> Status.Ok to R.string.tasks_state_done
            TaskState.STOPPED -> Status.Neutral to R.string.tasks_state_stopped
            TaskState.FAILED -> Status.Error to R.string.tasks_state_failed
            TaskState.IDLE -> Status.Neutral to R.string.tasks_state_idle
        }
    StatusPill(status, stringResource(text))
}

/** One call: a command as it was typed, or what a file tool did and to which file, with how it ended. */
@Composable
private fun CommandLine(tool: ToolUi) {
    val colors = MaterialTheme.colorScheme
    val (icon, tint, description) =
        when {
            tool.state == ToolState.WAITING ->
                Triple(R.drawable.ic_pending, colors.tertiary, R.string.tasks_command_waiting)

            tool.state == ToolState.RUNNING || tool.state == ToolState.PREPARING ->
                Triple(R.drawable.ic_pending, colors.onSurfaceVariant, R.string.tasks_command_running)

            tool.status == ToolRunStatus.OK && (tool.exitCode ?: 0) == 0 ->
                Triple(R.drawable.ic_check_circle, colors.primary, R.string.tasks_command_ok)

            tool.status == ToolRunStatus.DENIED || tool.status == ToolRunStatus.SKIPPED ||
                tool.state == ToolState.NOT_RUN || tool.status == ToolRunStatus.NOT_RUN ||
                tool.status == ToolRunStatus.CANCELLED ->
                Triple(R.drawable.ic_cancel, colors.onSurfaceVariant, R.string.tasks_command_not_run)

            else -> Triple(R.drawable.ic_cancel, colors.error, R.string.tasks_command_failed)
        }
    val shell = tool.name == CodingTools.RUN_SHELL
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(description),
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        if (!shell) {
            Icon(
                painterResource(toolIcon(tool.name)),
                contentDescription = stringResource(toolLabel(tool.name)),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            if (shell) "$ ${tool.target}" else tool.target,
            style = if (shell) {
                CodeTextStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = if (tool.state == ToolState.DONE) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/** "in 5 days" for the coming week; nothing for later or past times, where the date already says it. */
private fun relativeSoon(dueAt: Long, now: Long = System.currentTimeMillis()): String? {
    val ahead = dueAt - now
    if (ahead <= 0 || ahead > DateUtils.WEEK_IN_MILLIS) return null
    return DateUtils.getRelativeTimeSpanString(dueAt, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
