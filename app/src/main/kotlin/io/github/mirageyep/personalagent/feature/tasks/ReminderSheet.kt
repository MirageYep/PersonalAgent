package io.github.mirageyep.personalagent.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.DateRow
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.TimeRow
import io.github.mirageyep.personalagent.core.designsystem.component.cutAt
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import io.github.mirageyep.personalagent.feature.chat.reminderTime
import java.time.Instant
import java.time.ZoneId

/** Writes a new reminder, or changes [reminder]. */
@Composable
fun ReminderSheet(
    reminder: ReminderRowUi?,
    zone: ZoneId,
    full: Boolean,
    onSave: (text: String, at: Instant, repeat: Recurrence?) -> Unit,
    onOpenChat: (String) -> Unit,
    onDismiss: () -> Unit
) = CupcakeSheet(onDismiss) { close ->
    ReminderSheetContent(
        reminder = reminder,
        zone = zone,
        full = full,
        onSave = { text, at, repeat ->
            onSave(text, at, repeat)
            close()
        },
        onOpenChat = {
            // At once: the page below moves away with it.
            onDismiss()
            onOpenChat(it)
        }
    )
}

private val CutText = cutAt(Reminder.MAX_TEXT_CHARS)

@Composable
fun ReminderSheetContent(
    reminder: ReminderRowUi?,
    zone: ZoneId,
    full: Boolean,
    onSave: (text: String, at: Instant, repeat: Recurrence?) -> Unit,
    onOpenChat: (String) -> Unit,
    modifier: Modifier = Modifier,
    now: () -> Instant = Instant::now
) {
    val start =
        remember(reminder?.id) {
            if (reminder == null) ReminderDraft.new(now(), zone) else ReminderDraft.of(reminder, now(), zone)
        }
    val text = rememberTextFieldState(start.text)
    var date by rememberSaveable { mutableStateOf(start.date) }
    var time by rememberSaveable { mutableStateOf(start.time) }
    var repeat by rememberSaveable { mutableStateOf(start.repeat) }
    val draft = ReminderDraft(text.text.toString(), date, time, repeat)
    val recurrence = draft.recurrence(was = start, before = reminder?.repeat)
    val first = draft.first(recurrence, now(), zone)
    val blocked = full && reminder == null
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        Text(
            stringResource(if (reminder == null) R.string.reminder_new else R.string.reminder_edit),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        OutlinedTextField(
            state = text,
            label = { Text(stringResource(R.string.reminder_text)) },
            inputTransformation = CutText,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        RowGroup {
            DateRow(stringResource(R.string.reminder_date), date, now().atZone(zone).toLocalDate(), { date = it })
            TimeRow(stringResource(R.string.task_time), time, { time = it })
        }
        Text(stringResource(R.string.repeat_title), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            ChoiceChip(stringResource(R.string.repeat_never), repeat == null, { repeat = null })
            Repeat.entries.forEach { ChoiceChip(stringResource(it.label()), repeat == it, { repeat = it }) }
        }
        val problem =
            when {
                blocked -> R.string.reminder_limit
                first == null -> R.string.reminder_past
                else -> null
            }
        if (problem != null) {
            Text(
                stringResource(problem),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        } else if (recurrence != null && first != null) {
            // A Saturday is none of "Monday to Friday", so this can be later than the chosen date.
            Text(
                stringResource(R.string.task_next, reminderTime(first.toEpochMilli(), zone.id)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(
            // The time may have passed since the sheet was drawn.
            onClick = { draft.first(recurrence, now(), zone)?.let { onSave(draft.cleanText, it, recurrence) } },
            enabled = draft.ready && problem == null,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.action_save)) }
        reminder?.conversationId?.let { chat ->
            TextButton(onClick = { onOpenChat(chat) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.note_open_chat))
            }
        }
    }
}
