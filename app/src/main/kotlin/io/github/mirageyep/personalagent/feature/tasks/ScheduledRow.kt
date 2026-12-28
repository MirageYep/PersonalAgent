package io.github.mirageyep.personalagent.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.feature.chat.reminderTime

/** A scheduled task: when it runs, when next, and how the last run ended if that did not go well. A tap edits it. */
@Composable
internal fun ScheduledRow(task: ScheduledUi, actions: TasksActions, onDelete: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = { actions.onEditTask(task.id) },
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
                painterResource(R.drawable.ic_schedule),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(
                    task.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                listOfNotNull(task.recurrence?.let { scheduleText(it) }, stateText(task)).forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                task.problem?.let { ProblemPill(it) }
            }
            TaskMenu(task, actions, onDelete)
        }
    }
}

@Composable
private fun stateText(task: ScheduledUi): String? = when {
    task.running -> stringResource(R.string.tasks_state_running)
    task.paused -> stringResource(R.string.task_paused)
    else -> task.next?.let { stringResource(R.string.task_next, reminderTime(it, task.zoneId)) }
}

@Composable
private fun ProblemPill(result: TaskResult) {
    val (status, text) =
        when (result) {
            TaskResult.FAILED -> Status.Error to R.string.task_result_failed
            TaskResult.SKIPPED -> Status.Warning to R.string.task_result_skipped
            TaskResult.REFUSED -> Status.Warning to R.string.task_result_refused
            TaskResult.DONE, TaskResult.STOPPED -> return
        }
    StatusPill(status, stringResource(text), Modifier.padding(top = Spacing.xxs))
}

@Composable
private fun TaskMenu(task: ScheduledUi, actions: TasksActions, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun item(label: Int, icon: Int, destructive: Boolean = false, onClick: () -> Unit) = ActionItem(
        label = stringResource(label),
        onClick = {
            open = false
            onClick()
        },
        icon = icon,
        destructive = destructive
    )
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.persona_options, task.name)
            )
        }
        ActionMenu(open, { open = false }) {
            if (!task.running) {
                item(R.string.task_run_now, R.drawable.ic_play_arrow) { actions.onRunTask(task.id) }
            }
            // A schedule that cannot be read has to be set anew first.
            if (!task.paused) {
                item(R.string.task_pause, R.drawable.ic_pause) { actions.onTaskOn(task.id, false) }
            } else if (task.recurrence != null) {
                item(R.string.task_resume, R.drawable.ic_refresh) { actions.onTaskOn(task.id, true) }
            }
            task.chatId?.let { chat ->
                item(R.string.task_open_last, R.drawable.ic_forum) { actions.onOpenChat(chat, task.messageId) }
            }
            item(R.string.action_delete, R.drawable.ic_delete, destructive = true, onClick = onDelete)
        }
    }
}
