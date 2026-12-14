package io.github.mirageyep.personalagent.feature.personas

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.switcher.labelRes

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
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.personas_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.screenCompact, vertical = Spacing.s)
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
    fun item(label: Int, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(label)) },
        onClick = {
            menu = false
            onClick()
        }
    )
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screenCompact, vertical = Spacing.xs)
    ) {
        Row(
            Modifier.clickable {
                actions.onEdit(persona.id)
            }.padding(start = Spacing.l, top = Spacing.m, bottom = Spacing.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PersonaGlyph(persona.glyph)
            Column(Modifier.weight(1f).padding(start = Spacing.l)) {
                Text(
                    persona.name + if (isDefault) " · " + stringResource(R.string.persona_default) else "",
                    style = MaterialTheme.typography.titleMedium
                )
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
                DropdownMenu(menu, { menu = false }) {
                    if (!isDefault) item(R.string.persona_make_default) { actions.onSetDefault(persona.id) }
                    item(R.string.persona_duplicate) { actions.onDuplicate(persona.id) }
                    if (persona.isBuiltin) {
                        item(
                            R.string.persona_reset,
                            onReset
                        )
                    } else {
                        item(R.string.action_delete, onDelete)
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
        Text(
            stringResource(R.string.persona_pick),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = Spacing.screenCompact).semantics { heading() }
        )
        personas.forEach { p ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = p.id == selectedId, role = Role.RadioButton) { onSelect(p.id) }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = Spacing.screenCompact, vertical = Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PersonaGlyph(p.glyph)
                Column(Modifier.weight(1f).padding(horizontal = Spacing.l)) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        p.systemPrompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (p.id == selectedId) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
            }
        }
        TextButton(onClick = onManage, modifier = Modifier.padding(horizontal = Spacing.s)) {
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
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screenCompact)
                .padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                OutlinedTextField(
                    value = p.glyph,
                    onValueChange = { v -> onChange { it.copy(glyph = v.take(MAX_GLYPH)) } },
                    label = { Text(stringResource(R.string.persona_glyph)) },
                    singleLine = true,
                    modifier = Modifier.width(88.dp)
                )
                OutlinedTextField(
                    value = p.name,
                    onValueChange = { v -> onChange { it.copy(name = v) } },
                    label = { Text(stringResource(R.string.persona_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = p.systemPrompt,
                onValueChange = { v -> onChange { it.copy(systemPrompt = v) } },
                label = { Text(stringResource(R.string.persona_prompt)) },
                supportingText = { Text(stringResource(R.string.persona_prompt_hint)) },
                minLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = p.greeting.orEmpty(),
                onValueChange = { v -> onChange { it.copy(greeting = v.ifEmpty { null }) } },
                label = { Text(stringResource(R.string.persona_greeting)) },
                supportingText = { Text(stringResource(R.string.persona_greeting_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            val same = stringResource(R.string.persona_same_as_app)
            ChoiceRow(
                title = stringResource(R.string.persona_model),
                value = state.models.firstOrNull { it.ref == p.preferredModelRef }?.name ?: same,
                options = listOf(null to same) + state.models.map { it.ref to "${it.name} · ${it.providerName}" }
            ) { ref -> onChange { it.copy(preferredModelRef = ref) } }
            ChoiceRow(
                title = stringResource(R.string.persona_effort),
                value = p.defaultEffort?.let { stringResource(it.labelRes()) } ?: same,
                options = listOf(null to same) + ReasoningEffort.entries.map { it to stringResource(it.labelRes()) }
            ) { effort -> onChange { it.copy(defaultEffort = effort) } }
            SwitchRow(
                title = stringResource(R.string.persona_memory),
                supporting = stringResource(R.string.persona_memory_summary),
                checked = p.usesMemory,
                onChange = { v -> onChange { it.copy(usesMemory = v) } }
            )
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
private const val MAX_GLYPH = 12

/** A row that opens a menu of choices. */
@Composable
fun <T> ChoiceRow(
    title: String,
    value: String,
    options: List<Pair<T, String>>,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    @DrawableRes leadingIcon: Int? = null,
    onSelect: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.DropdownList) { open = true }
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    painterResource(leadingIcon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = Spacing.m)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (supporting != null) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (option, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}
