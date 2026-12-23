package io.github.mirageyep.personalagent.feature.modes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.personas.toChoice
import io.github.mirageyep.personalagent.feature.switcher.effortChoices
import io.github.mirageyep.personalagent.feature.switcher.labelRes

/** What a mode sets, in words: persona · model · level. */
@Composable
fun modeSummary(mode: ModeUi): String = listOfNotNull(
    mode.persona,
    mode.model?.let { if (mode.modelOff) stringResource(R.string.mode_model_off, it) else it },
    mode.effort?.let { effort -> effort.labelRes()?.let { stringResource(it) } ?: effort.value }
).joinToString(" · ").ifEmpty { stringResource(R.string.mode_follows_defaults) }

class ModesActions(
    val onBack: () -> Unit = {},
    /** Null creates a new mode. */
    val onEdit: (String?) -> Unit = {},
    val onMove: (id: String, up: Boolean) -> Unit = { _, _ -> },
    val onDelete: (String) -> Unit = {}
)

@Composable
fun ModesRoute(onBack: () -> Unit, onEdit: (String?) -> Unit, viewModel: ModesViewModel = hiltViewModel()) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    ModesScreen(
        data = data,
        actions =
            ModesActions(
                onBack = onBack,
                onEdit = onEdit,
                onMove = { id, up -> viewModel.move(id, up) },
                onDelete = { viewModel.delete(it) }
            )
    )
}

@Composable
fun ModesScreen(data: ModesData, actions: ModesActions, modifier: Modifier = Modifier) {
    var deleting by remember { mutableStateOf<ModeUi?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(R.string.modes_title),
                onBack = actions.onBack,
                actions = {
                    IconButton(onClick = { actions.onEdit(null) }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.mode_new))
                    }
                }
            )
        }
    ) { padding ->
        if (data.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            if (data.modes.isEmpty()) {
                EmptyState(
                    icon = R.drawable.ic_layers,
                    title = stringResource(R.string.modes_empty_title),
                    body = stringResource(R.string.modes_empty_body),
                    modifier = Modifier.fillMaxWidth(),
                    action = {
                        Button(onClick = { actions.onEdit(null) }) { Text(stringResource(R.string.mode_new)) }
                    }
                )
                return@PageColumn
            }
            Text(
                stringResource(R.string.modes_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            RowGroup {
                data.modes.forEachIndexed { i, mode ->
                    ListRow(
                        title = mode.name,
                        supporting = modeSummary(mode),
                        trailing = {
                            ModeMenu(
                                mode = mode,
                                canMoveUp = i > 0,
                                canMoveDown = i < data.modes.lastIndex,
                                onMove = { up -> actions.onMove(mode.id, up) },
                                onDelete = { deleting = mode }
                            )
                        },
                        onClick = { actions.onEdit(mode.id) }
                    )
                }
            }
        }
    }
    deleting?.let { mode ->
        ConfirmDialog(
            title = stringResource(R.string.persona_delete_title, mode.name),
            text = stringResource(R.string.mode_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                deleting = null
                actions.onDelete(mode.id)
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun ModeMenu(
    mode: ModeUi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (up: Boolean) -> Unit,
    onDelete: () -> Unit
) {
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
                contentDescription = stringResource(R.string.persona_options, mode.name)
            )
        }
        ActionMenu(open, { open = false }) {
            if (canMoveUp) item(R.string.action_move_up, R.drawable.ic_arrow_upward) { onMove(true) }
            if (canMoveDown) item(R.string.action_move_down, R.drawable.ic_arrow_downward) { onMove(false) }
            item(R.string.action_delete, R.drawable.ic_delete, destructive = true, onClick = onDelete)
        }
    }
}

/** Cuts a long name in the field already, so that it shows what is saved. */
private val CutModeName = InputTransformation {
    val fits = cutModeName(asCharSequence().toString()).length
    if (fits < length) delete(fits, length)
}

class ModeEditorActions(
    val onName: (String) -> Unit = {},
    val onPersona: (String?) -> Unit = {},
    val onModel: (String?) -> Unit = {},
    val onEffort: (ReasoningEffort?) -> Unit = {},
    val onSave: () -> Unit = {},
    val onClose: () -> Unit = {}
)

@Composable
fun ModeEditorRoute(
    modeId: String?,
    onClose: () -> Unit,
    viewModel: ModeEditorViewModel =
        hiltViewModel<ModeEditorViewModel, ModeEditorViewModel.Factory>(key = "mode:$modeId") { it.create(modeId) }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModeEditorScreen(
        state = state,
        actions =
            ModeEditorActions(
                onName = viewModel::setName,
                onPersona = viewModel::setPersona,
                onModel = viewModel::setModel,
                onEffort = viewModel::setEffort,
                onSave = { viewModel.save(onClose) },
                onClose = onClose
            )
    )
}

@Composable
fun ModeEditorScreen(state: ModeEditorState, actions: ModeEditorActions, modifier: Modifier = Modifier) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (state.changed) leaving = true else actions.onClose() }
    BackHandler(enabled = state.changed) { leaving = true }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(if (state.isNew) R.string.mode_new else R.string.mode_edit),
                onBack = close,
                actions = {
                    TextButton(onClick = actions.onSave, enabled = state.canSave) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )
        }
    ) { padding ->
        val mode = state.draft ?: return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            OutlinedTextField(
                state = rememberLinkedTextFieldState(mode.name, actions.onName),
                label = { Text(stringResource(R.string.persona_name)) },
                inputTransformation = CutModeName,
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            val default = stringResource(R.string.persona_default)
            RowGroup {
                ChoiceRow(
                    title = stringResource(R.string.plus_persona),
                    choices = listOf(Choice(null, default)) + state.personas.map { Choice(it.id, it.name) },
                    selected = mode.personaId,
                    onSelect = actions.onPersona
                )
                ChoiceRow(
                    title = stringResource(R.string.persona_model),
                    choices =
                        listOf(Choice(null, default)) +
                            state.models.map { m ->
                                val choice = m.toChoice()
                                if (m.off) {
                                    choice.copy(
                                        label = stringResource(R.string.mode_model_off, m.name)
                                    )
                                } else {
                                    choice
                                }
                            },
                    selected = mode.modelRef,
                    onSelect = actions.onModel,
                    about = stringResource(R.string.mode_model_about)
                )
                ChoiceRow(
                    title = stringResource(R.string.persona_effort),
                    choices = effortChoices(default, state.efforts),
                    selected = mode.effort,
                    onSelect = actions.onEffort
                )
            }
        }
    }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.persona_discard_title),
            text = stringResource(R.string.mode_discard_body),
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
