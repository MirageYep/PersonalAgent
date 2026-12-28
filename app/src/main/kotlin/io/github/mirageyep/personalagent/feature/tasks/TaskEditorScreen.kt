package io.github.mirageyep.personalagent.feature.tasks

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.TimeRow
import io.github.mirageyep.personalagent.core.designsystem.component.cutAt
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberNotificationPermissionRequest
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import io.github.mirageyep.personalagent.feature.modes.TargetRows
import java.math.BigDecimal
import java.math.MathContext
import java.time.DayOfWeek
import java.time.LocalTime

class TaskEditorActions(
    val onName: (String) -> Unit = {},
    val onPrompt: (String) -> Unit = {},
    val onSchedule: (ScheduleDraft) -> Unit = {},
    val onPersona: (String?) -> Unit = {},
    val onModel: (String?) -> Unit = {},
    val onEffort: (ReasoningEffort?) -> Unit = {},
    val onWithWeek: (Boolean) -> Unit = {},
    val onInJournal: (Boolean) -> Unit = {},
    val onExactAlarms: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onClose: () -> Unit = {}
)

@Composable
fun TaskEditorRoute(taskId: String?, onClose: () -> Unit) {
    val proposal = if (taskId == ScheduledTask.REFLECTION_ID) reflection() else null
    val viewModel =
        hiltViewModel<TaskEditorViewModel, TaskEditorViewModel.Factory>(key = "task:$taskId") {
            it.create(taskId, proposal)
        }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ask = rememberNotificationPermissionRequest(settings = false) { onClose() }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    TaskEditorScreen(
        state = state,
        actions =
            TaskEditorActions(
                onName = viewModel::setName,
                onPrompt = viewModel::setPrompt,
                onSchedule = viewModel::setSchedule,
                onPersona = viewModel::setPersona,
                onModel = viewModel::setModel,
                onEffort = viewModel::setEffort,
                onWithWeek = viewModel::setWithWeek,
                onInJournal = viewModel::setInJournal,
                onExactAlarms = {
                    val intent =
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:${context.packageName}")
                        )
                    runCatching { context.startActivity(intent) }
                },
                onSave = { viewModel.save { first -> if (first) ask() else onClose() } },
                onClose = onClose
            )
    )
}

/** The weekly reflection as the editor proposes it: an ordinary task, and none at all until the user saves it. */
@Composable
private fun reflection() = ScheduledTask(
    id = ScheduledTask.REFLECTION_ID,
    name = stringResource(R.string.reflection_title),
    prompt = stringResource(R.string.reflection_prompt),
    schedule = Recurrence.Weekly(setOf(DayOfWeek.SUNDAY), LocalTime.of(18, 0)).encode(),
    personaId = BuiltinPersonas.JOURNAL_ID,
    withWeek = true,
    inJournal = true,
    createdAt = 0,
    updatedAt = 0
)

private val CutName = cutAt(ScheduledTask.MAX_NAME_CHARS)
private val CutPrompt = cutAt(ScheduledTask.MAX_PROMPT_CHARS)

@Composable
fun TaskEditorScreen(state: TaskEditorState, actions: TaskEditorActions, modifier: Modifier = Modifier) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (state.changed) leaving = true else actions.onClose() }
    BackHandler(enabled = state.changed) { leaving = true }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title =
                    when {
                        state.loading -> ""
                        state.isNew -> stringResource(R.string.task_new)
                        else -> stringResource(R.string.task_edit)
                    },
                onBack = close,
                actions = {
                    TextButton(onClick = actions.onSave, enabled = state.result != null) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )
        }
    ) { padding ->
        val task = state.draft ?: return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            if (state.isNew && state.full) {
                Text(
                    stringResource(R.string.task_limit),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            OutlinedTextField(
                state = rememberLinkedTextFieldState(task.name, actions.onName),
                label = { Text(stringResource(R.string.persona_name)) },
                inputTransformation = CutName,
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                state = rememberLinkedTextFieldState(task.prompt, actions.onPrompt),
                label = { Text(stringResource(R.string.task_prompt)) },
                placeholder = { Text(stringResource(R.string.task_prompt_hint)) },
                supportingText =
                    task.prompt.length.takeIf { it > ScheduledTask.MAX_PROMPT_CHARS / 2 }?.let { length ->
                        { Text(stringResource(R.string.memory_length, length, ScheduledTask.MAX_PROMPT_CHARS)) }
                    },
                inputTransformation = CutPrompt,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 10),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            ScheduleRows(state.schedule, actions.onSchedule)
            if (!state.exactAlarms) {
                RowGroup {
                    ListRow(
                        title = stringResource(R.string.task_exact_off),
                        leadingIcon = R.drawable.ic_alarm,
                        trailing = { Chevron() },
                        onClick = actions.onExactAlarms
                    )
                }
            }
            if (state.journal) {
                RowGroup {
                    SwitchRow(
                        title = stringResource(R.string.task_journal),
                        supporting = stringResource(R.string.task_journal_about),
                        checked = task.inJournal,
                        onChange = actions.onInJournal
                    )
                }
            }
            // In the journal its own persona and model answer.
            if (!(state.journal && task.inJournal)) {
                TargetRows(state.target, actions.onPersona, actions.onModel, actions.onEffort)
            }
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.task_week),
                    supporting = stringResource(R.string.task_week_about),
                    checked = task.withWeek,
                    onChange = actions.onWithWeek
                )
            }
            About(state, task.run.lastCostUsd)
        }
    }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.persona_discard_title),
            text = stringResource(R.string.task_discard_body),
            confirmLabel = stringResource(R.string.persona_discard),
            destructive = true,
            onConfirm = {
                leaving = false
                actions.onClose()
            },
            onDismiss = { leaving = false }
        )
    }
}

/** How often, on which days and at what time. */
@Composable
private fun ScheduleRows(schedule: ScheduleDraft, onChange: (ScheduleDraft) -> Unit) = RowGroup {
    ChoiceRow(
        title = stringResource(R.string.repeat_title),
        choices =
            ScheduleDraft.KINDS.map {
                val label = if (it == Repeat.WEEKLY) R.string.repeat_days else it.label()
                Choice(it, stringResource(label))
            },
        selected = schedule.repeat,
        onSelect = { onChange(schedule.copy(repeat = it)) }
    )
    when (schedule.repeat) {
        Repeat.WEEKLY -> {
            val locale = LocalConfiguration.current.locales[0]
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                weekFrom(locale).forEach { day ->
                    ChoiceChip(
                        dayName(day, locale),
                        selected = day in schedule.days,
                        onClick = { onChange(schedule.toggle(day)) },
                        several = true
                    )
                }
            }
        }

        Repeat.MONTHLY ->
            ChoiceRow(
                title = stringResource(R.string.reminder_date),
                choices = (1..31).map { Choice(it, stringResource(R.string.schedule_month_day, it)) },
                selected = schedule.monthDay,
                onSelect = { onChange(schedule.copy(monthDay = it)) },
                about = stringResource(R.string.schedule_month_short)
            )

        else -> Unit
    }
    TimeRow(stringResource(R.string.task_time), schedule.time, { onChange(schedule.copy(time = it)) })
}

/** What a run may do and what it costs. */
@Composable
private fun About(state: TaskEditorState, lastCost: Double?) = Column(
    Modifier.padding(horizontal = Spacing.l),
    verticalArrangement = Arrangement.spacedBy(Spacing.s)
) {
    val limits =
        when (state.reach) {
            TaskReach.ALL, TaskReach.WEEK -> null
            TaskReach.NO_SEARCH -> R.string.task_no_search
            TaskReach.NO_TOOLS -> R.string.task_no_tools
        }
    val cost =
        when {
            state.costUnknown -> stringResource(R.string.task_cost_unknown)

            // Free models, and none at all.
            state.cost == null || state.cost.to == 0.0 -> null

            else ->
                stringResource(
                    R.string.task_cost,
                    roughly(state.cost.from),
                    roughly(state.cost.to),
                    roughly(state.cost.month)
                )
        }
    val last = lastCost?.let { stringResource(R.string.task_cost_last, CostCalculator.format(it)) }
    listOfNotNull(
        stringResource(
            if (state.reach == TaskReach.WEEK) R.string.task_tools_about_week else R.string.task_tools_about
        ),
        limits?.let { stringResource(it) },
        listOfNotNull(cost, last).joinToString(" ").ifEmpty { null }
    ).forEach {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Two digits are all that a guess is worth. */
private fun roughly(usd: Double) = CostCalculator.format(BigDecimal(usd).round(MathContext(2)).toDouble())
