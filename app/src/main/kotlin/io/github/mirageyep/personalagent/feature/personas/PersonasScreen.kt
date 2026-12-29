package io.github.mirageyep.personalagent.feature.personas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.OptionRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.cutAt
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.feature.providers.Tag
import io.github.mirageyep.personalagent.feature.switcher.effortChoices

class PersonasActions(
    val onBack: () -> Unit = {},
    /** Null creates a new persona. */
    val onEdit: (String?) -> Unit = {},
    val onSetDefault: (String) -> Unit = {},
    val onDuplicate: (String) -> Unit = {},
    val onReset: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {}
)

@Composable
fun PersonasRoute(onBack: () -> Unit, onEdit: (String?) -> Unit, viewModel: PersonasViewModel = hiltViewModel()) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    PersonasScreen(
        data = data,
        actions =
            PersonasActions(
                onBack = onBack,
                onEdit = onEdit,
                onSetDefault = { viewModel.setDefault(it) },
                onDuplicate = { id ->
                    viewModel.duplicate(id, { resources.getString(R.string.persona_copy_name, it) }, onEdit)
                },
                onReset = { viewModel.reset(it) },
                onDelete = { viewModel.delete(it) }
            )
    )
}

@Composable
fun PersonasScreen(data: PersonasData, actions: PersonasActions, modifier: Modifier = Modifier) {
    var deleting by remember { mutableStateOf<Persona?>(null) }
    var resetting by remember { mutableStateOf<Persona?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(R.string.personas_title),
                onBack = actions.onBack,
                actions = {
                    IconButton(onClick = { actions.onEdit(null) }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.persona_new))
                    }
                }
            )
        }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                stringResource(R.string.personas_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Spacing.xs)
            )
            data.personas.forEach { p ->
                PersonaCard(
                    persona = p,
                    isDefault = p.id == data.defaultId,
                    actions = actions,
                    onReset = { resetting = p },
                    onDelete = { deleting = p }
                )
            }
        }
    }
    deleting?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.persona_delete_title, p.name),
            text = stringResource(R.string.persona_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                deleting = null
                actions.onDelete(p.id)
            },
            onDismiss = { deleting = null }
        )
    }
    resetting?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.persona_reset_title, p.name),
            text = stringResource(R.string.persona_reset_body),
            confirmLabel = stringResource(R.string.persona_reset),
            destructive = true,
            onConfirm = {
                resetting = null
                actions.onReset(p.id)
            },
            onDismiss = { resetting = null }
        )
    }
}

@Composable
private fun PersonaCard(
    persona: Persona,
    isDefault: Boolean,
    actions: PersonasActions,
    onReset: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }

    @Composable
    fun item(label: Int, destructive: Boolean = false, onClick: () -> Unit) = ActionItem(
        label = stringResource(label),
        onClick = {
            menu = false
            onClick()
        },
        destructive = destructive
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.clickable {
                actions.onEdit(persona.id)
            }.padding(start = Spacing.l, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PersonaGlyph(persona.glyph)
            Column(Modifier.weight(1f).padding(start = Spacing.l)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    Text(
                        persona.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isDefault) Tag(stringResource(R.string.persona_default), emphasized = true)
                }
                Text(
                    persona.systemPrompt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.persona_options, persona.name)
                    )
                }
                ActionMenu(menu, { menu = false }) {
                    if (!isDefault) item(R.string.persona_make_default) { actions.onSetDefault(persona.id) }
                    item(R.string.persona_duplicate) { actions.onDuplicate(persona.id) }
                    if (persona.isBuiltin) {
                        item(R.string.persona_reset, onClick = onReset)
                    } else {
                        item(R.string.action_delete, destructive = true, onClick = onDelete)
                    }
                }
            }
        }
    }
}

/** Decorative: the name is always next to it. */
@Composable
private fun PersonaGlyph(glyph: String) {
    Box(Modifier.size(40.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Text(glyph, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
    }
}

/** For a bottom sheet: who should answer. */
@Composable
fun PersonaPickerContent(
    personas: List<Persona>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl)) {
        SheetTitle(stringResource(R.string.persona_pick))
        personas.forEach { p ->
            OptionRow(
                title = p.name,
                selected = p.id == selectedId,
                onClick = { onSelect(p.id) },
                supporting = p.systemPrompt,
                leading = { PersonaGlyph(p.glyph) }
            )
        }
        TextButton(onClick = onManage, modifier = Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.xs)) {
            Text(stringResource(R.string.persona_manage))
        }
    }
}

@Composable
fun PersonaEditorRoute(
    personaId: String?,
    onClose: () -> Unit,
    viewModel: PersonaEditorViewModel =
        hiltViewModel<PersonaEditorViewModel, PersonaEditorViewModel.Factory>(key = "persona:$personaId") {
            it.create(personaId)
        }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PersonaEditorScreen(state, viewModel::change, { viewModel.save(onClose) }, onClose)
}

@Composable
fun PersonaEditorScreen(
    state: PersonaEditorState,
    onChange: ((Persona) -> Persona) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (state.changed) leaving = true else onClose() }
    BackHandler(enabled = state.changed) { leaving = true }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = stringResource(if (state.isNew) R.string.persona_new else R.string.persona_edit),
                onBack = close,
                actions = {
                    TextButton(onClick = onSave, enabled = state.canSave) { Text(stringResource(R.string.action_save)) }
                }
            )
        }
    ) { padding ->
        val p = state.draft ?: return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                OutlinedTextField(
                    state = rememberLinkedTextFieldState(p.glyph, { v -> onChange { it.copy(glyph = v) } }),
                    label = { Text(stringResource(R.string.persona_glyph)) },
                    inputTransformation = CutGlyph,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.width(88.dp)
                )
                OutlinedTextField(
                    state = rememberLinkedTextFieldState(p.name, { v -> onChange { it.copy(name = v) } }),
                    label = { Text(stringResource(R.string.persona_name)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                state = rememberLinkedTextFieldState(p.systemPrompt, { v -> onChange { it.copy(systemPrompt = v) } }),
                label = { Text(stringResource(R.string.persona_prompt)) },
                supportingText = { Text(stringResource(R.string.persona_prompt_hint)) },
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                state =
                    rememberLinkedTextFieldState(
                        p.greeting.orEmpty(),
                        { v -> onChange { it.copy(greeting = v.ifEmpty { null }) } }
                    ),
                label = { Text(stringResource(R.string.persona_greeting)) },
                supportingText = { Text(stringResource(R.string.persona_greeting_hint)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            val same = stringResource(R.string.persona_same_as_app)
            RowGroup {
                ChoiceRow(
                    title = stringResource(R.string.persona_model),
                    choices = listOf(Choice(null, same)) + state.models.map { it.toChoice() },
                    selected = p.preferredModelRef,
                    onSelect = { ref -> onChange { it.copy(preferredModelRef = ref) } }
                )
                ChoiceRow(
                    title = stringResource(R.string.persona_effort),
                    choices = effortChoices(same, state.models.levelsFor(p.preferredModelRef, p.defaultEffort)),
                    selected = p.defaultEffort,
                    onSelect = { effort -> onChange { it.copy(defaultEffort = effort) } }
                )
                SwitchRow(
                    title = stringResource(R.string.persona_memory),
                    supporting = stringResource(R.string.persona_memory_summary),
                    checked = p.usesMemory,
                    onChange = { v -> onChange { it.copy(usesMemory = v) } }
                )
                SwitchRow(
                    title = stringResource(R.string.persona_tools),
                    supporting = stringResource(R.string.persona_tools_summary),
                    checked = p.toolsEnabled,
                    onChange = { v -> onChange { it.copy(toolsEnabled = v) } }
                )
            }
        }
    }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.persona_discard_title),
            text = stringResource(R.string.persona_discard_body),
            confirmLabel = stringResource(R.string.persona_discard),
            destructive = true,
            onConfirm = {
                leaving = false
                onClose()
            },
            onDismiss = { leaving = false }
        )
    }
}

/** Emoji can take several characters (families, flags, skin tones). */
private val CutGlyph = cutAt(12)
