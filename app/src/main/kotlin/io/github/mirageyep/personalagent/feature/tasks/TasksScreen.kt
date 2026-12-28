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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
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
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.feature.chat.reminderTime
import io.github.mirageyep.personalagent.feature.chat.toolIcon
import io.github.mirageyep.personalagent.feature.chat.toolLabel
import java.time.Instant

class TasksActions(
    val onBack: (() -> Unit)? = null,
    val onOpenChat: (id: String, messageId: String?) -> Unit = { _, _ -> },
    /** Null makes a new task. */
    val onEditTask: (String?) -> Unit = {},
    val onRunTask: (String) -> Unit = {},
    val onTaskOn: (id: String, on: Boolean) -> Unit = { _, _ -> },
    val onDeleteTask: (String) -> Unit = {},
    /** Without an id it is a new one. */
    val onSaveReminder: (id: String?, text: String, at: Instant, repeat: Recurrence?) -> Unit = { _, _, _, _ -> },
    val onCancelReminder: (String) -> Unit = {},
    val onDismissReminder: (String) -> Unit = {},
    val onAllowNotifications: () -> Unit = {}
)

@Composable
fun TasksRoute(
    onOpenChat: (id: String, messageId: String?) -> Unit,
    onEditTask: (String?) -> Unit,
    onBack: () -> Unit,
    viewModel: TasksViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val allow = rememberNotificationPermissionRequest { viewModel.refreshNotifications() }
    val ask = rememberNotificationPermissionRequest(settings = false) { viewModel.refreshNotifications() }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotifications()
        onPauseOrDispose {}
    }
    TasksScreen(
        state,
        TasksActions(
            onBack = onBack,
            onOpenChat = onOpenChat,
            onEditTask = onEditTask,
            onRunTask = { viewModel.runNow(it) { chat -> onOpenChat(chat, null) } },
            onTaskOn = { id, on -> viewModel.setEnabled(id, on) },
            onDeleteTask = { viewModel.deleteTask(it) },
            onSaveReminder = { id, text, at, repeat ->
                viewModel.saveReminder(id, text, at, repeat)
                if (!state.notificationsOn) ask()
            },
            onCancelReminder = { viewModel.cancelReminder(it) },
            onDismissReminder = { viewModel.dismissReminder(it) },
            onAllowNotifications = allow
        )
    )
}

/**
 * Scheduled tasks, reminders, chats in terminal mode, and any chat that waits for you: whether each is done, waits or
 * still runs, and its latest calls. It covers Home, which a swipe toward the end, Back or the arrow brings back.
 */
@Composable
fun TasksScreen(state: TasksUiState, actions: TasksActions, modifier: Modifier = Modifier) {
    var deleting by remember { mutableStateOf<ScheduledUi?>(null) }
    var writing by rememberSaveable { mutableStateOf(false) }
    var changingId by rememberSaveable { mutableStateOf<String?>(null) }
    // As it was when the sheet opened: it may come, and so leave the list, while the user changes it.
    val changing = remember(changingId, state.loading) { state.reminders.firstOrNull { it.id == changingId } }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(R.string.tasks_title),
                onBack = actions.onBack,
                actions = { AddMenu(onTask = { actions.onEditTask(null) }, onReminder = { writing = true }) }
            )
        }
    ) { padding ->
        when {
            state.loading -> Unit

            state.tasks.isEmpty() && state.reminders.isEmpty() && state.scheduled.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = R.drawable.ic_schedule,
                        title = stringResource(R.string.tasks_empty_title),
                        body = stringResource(R.string.tasks_empty_body),
                        action = {
                            Button(onClick = { actions.onEditTask(null) }) { Text(stringResource(R.string.task_new)) }
                        }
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
                    val timed = state.scheduled.isNotEmpty() || state.reminders.isNotEmpty()
                    if (timed && !state.notificationsOn) {
                        item(key = "notifications-off") { NotificationsBanner(actions.onAllowNotifications, row) }
                    }
                    if (state.scheduled.isNotEmpty()) {
                        item(key = "scheduled") { SectionHeader(stringResource(R.string.tasks_scheduled), row) }
                        items(state.scheduled, key = { "s:" + it.id }) { task ->
                            ScheduledRow(task, actions, onDelete = { deleting = task }, row.animateItem())
                        }
                    }
                    if (state.reminders.isNotEmpty()) {
                        item(key = "reminders") { SectionHeader(stringResource(R.string.tasks_reminders), row) }
                        items(state.reminders, key = { "r:" + it.id }) { reminder ->
                            ReminderRow(
                                reminder,
                                onEdit = { changingId = reminder.id },
                                onCancel = { actions.onCancelReminder(reminder.id) },
                                onDismiss = { actions.onDismissReminder(reminder.id) },
                                modifier = row.animateItem()
                            )
                        }
                    }
                    if (timed && state.tasks.isNotEmpty()) {
                        item(key = "chats") { SectionHeader(stringResource(R.string.tasks_chats), row) }
                    }
                    items(state.tasks, key = { it.id }) { task ->
                        TaskCard(task, { actions.onOpenChat(task.id, null) }, row.animateItem())
                    }
                }
            }
        }
    }
    if (writing || changing != null) {
        ReminderSheet(
            reminder = changing,
            zone = state.zone,
            full = state.remindersFull,
            onSave = { text, at, repeat -> actions.onSaveReminder(changing?.id, text, at, repeat) },
            onOpenChat = { actions.onOpenChat(it, null) },
            onDismiss = {
                writing = false
                changingId = null
            }
        )
    }
    deleting?.let { task ->
        ConfirmDialog(
            title = stringResource(R.string.persona_delete_title, task.name),
            text = stringResource(R.string.task_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                deleting = null
                actions.onDeleteTask(task.id)
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun AddMenu(onTask: () -> Unit, onReminder: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.action_add))
        }
        ActionMenu(open, { open = false }) {
            ActionItem(
                stringResource(R.string.task_new),
                onClick = {
                    open = false
                    onTask()
                },
                icon = R.drawable.ic_schedule
            )
            ActionItem(
                stringResource(R.string.reminder_new),
                onClick = {
                    open = false
                    onReminder()
                },
                icon = R.drawable.ic_alarm
            )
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

/** A reminder: its text, when it is due, and Cancel; a missed one says so and can be dismissed. A tap edits it. */
@Composable
private fun ReminderRow(
    reminder: ReminderRowUi,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier
) {
    Surface(
        onClick = onEdit,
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
