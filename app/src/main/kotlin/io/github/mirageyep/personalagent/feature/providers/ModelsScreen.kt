package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.component.rememberFullSheetState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing

@Composable
fun ModelsRoute(providerId: String, onBack: () -> Unit) {
    val viewModel = hiltViewModel<ModelsViewModel, ModelsViewModel.Factory> { it.create(providerId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModelsScreen(
        state = state,
        onBack = onBack,
        onFetch = viewModel::fetch,
        onAddManual = viewModel::addManual,
        onEnabled = viewModel::setEnabled,
        onFavorite = viewModel::toggleFavorite,
        onUse = viewModel::useAsDefault,
        onMove = viewModel::move,
        onDelete = viewModel::delete,
        onSaveModel = viewModel::save,
        onTogglePick = viewModel::togglePick,
        onPickAll = viewModel::setAllPicked,
        onApplyPicker = viewModel::applyPicker,
        onClosePicker = viewModel::closePicker
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    state: ModelsUiState,
    onBack: () -> Unit,
    onFetch: () -> Unit,
    onAddManual: (String) -> Unit,
    onEnabled: (ModelConfig, Boolean) -> Unit,
    onFavorite: (ModelConfig) -> Unit,
    onUse: (ModelConfig) -> Unit,
    onMove: (ModelConfig, Boolean) -> Unit,
    onDelete: (ModelConfig) -> Unit,
    onSaveModel: (ModelConfig) -> Unit,
    onTogglePick: (String) -> Unit,
    onPickAll: (Collection<String>, Boolean) -> Unit,
    onApplyPicker: () -> Unit,
    onClosePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ModelConfig?>(null) }
    var deleting by remember { mutableStateOf<ModelConfig?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = state.providerName.ifEmpty { stringResource(R.string.models_title) },
                onBack = onBack,
                actions = {
                    TextButton(onClick = onFetch) { Text(stringResource(R.string.models_fetch)) }
                    IconButton(onClick = { adding = true }) {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            contentDescription = stringResource(R.string.models_add_manual)
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (!state.loading && state.rows.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    icon = R.drawable.ic_neurology,
                    title = stringResource(R.string.models_empty_title),
                    body = stringResource(R.string.models_empty_body),
                    action = { Button(onClick = onFetch) { Text(stringResource(R.string.models_fetch)) } }
                )
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.models_add_manual)) }
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
                items(state.rows, key = { it.model.id }) { row ->
                    val index = state.rows.indexOf(row)
                    ModelRow(
                        row = row,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.rows.lastIndex,
                        onEnabled = { onEnabled(row.model, it) },
                        onFavorite = { onFavorite(row.model) },
                        onUse = { onUse(row.model) },
                        onEdit = { editing = row.model },
                        onMove = { up -> onMove(row.model, up) },
                        onDelete = { deleting = row.model }
                    )
                }
            }
        }
    }
    state.picker?.let { picker ->
        ModalBottomSheet(onDismissRequest = onClosePicker, sheetState = rememberFullSheetState()) {
            ModelPickerContent(picker, onTogglePick, onPickAll, onApplyPicker)
        }
    }
    if (adding) {
        AddModelDialog(onAdd = {
            adding = false
            onAddManual(it)
        }, onDismiss = { adding = false })
    }
    editing?.let { m ->
        ModelEditorDialog(m, onSave = {
            editing = null
            onSaveModel(it)
        }, onDismiss = { editing = null })
    }
    deleting?.let { m ->
        ConfirmDialog(
            title = stringResource(R.string.models_delete_title, m.displayName),
            text = stringResource(R.string.models_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                deleting = null
                onDelete(m)
            },
            onDismiss = { deleting = null },
            destructive = true
        )
    }
}

@Composable
private fun ModelRow(
    row: ModelRowUi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEnabled: (Boolean) -> Unit,
    onFavorite: () -> Unit,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onMove: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val m = row.model
    var menu by remember { mutableStateOf(false) }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            IconToggleButton(checked = m.favorite, onCheckedChange = { onFavorite() }) {
                Icon(
                    painterResource(if (m.favorite) R.drawable.ic_star_filled else R.drawable.ic_star),
                    contentDescription = stringResource(R.string.models_favorite),
                    tint = if (m.favorite) MaterialTheme.colorScheme.primary else LocalContentColor.current
                )
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(
                    metaLine(m.modelId, m.contextWindow, m.pricing),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    CapabilityTags(m.capabilities)
                    if (row.missing) StatusPill(Status.Warning, stringResource(R.string.models_missing))
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = m.enabled,
                    onCheckedChange = onEnabled,
                    modifier = Modifier.semantics { contentDescription = m.displayName }
                )
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.providers_more, m.displayName)
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val close = { menu = false }
                    if (!row.isDefault) MenuAction(R.string.models_use_default, close, onUse)
                    MenuAction(R.string.action_edit, close, onEdit)
                    if (canMoveUp) MenuAction(R.string.action_move_up, close) { onMove(true) }
                    if (canMoveDown) MenuAction(R.string.action_move_down, close) { onMove(false) }
                    MenuAction(R.string.action_delete, close, onDelete)
                }
            }
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                m.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = if (m.enabled) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (row.isDefault) Tag(stringResource(R.string.models_default), emphasized = true)
        }
    }
}

private fun metaLine(modelId: String, contextWindow: Int?, pricing: ModelPricing?) =
    listOf(modelId, modelMeta(contextWindow, pricing)).filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun MenuAction(label: Int, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
        close()
        action()
    })
}

/** Fetched-model checklist: saved and new ids, with "not listed" flags. Nothing is deleted from here. */
@Composable
fun ModelPickerContent(
    picker: PickerUi,
    onToggle: (String) -> Unit,
    onPickAll: (Collection<String>, Boolean) -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown =
        picker.items.filter {
            val q = query.trim()
            q.isEmpty() || it.modelId.contains(q, ignoreCase = true) ||
                it.info.displayName.contains(q, ignoreCase = true)
        }
    Column(modifier.fillMaxWidth().padding(bottom = Spacing.l)) {
        Text(
            stringResource(R.string.picker_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = Spacing.l)
        )
        if (picker.loading) {
            Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(stringResource(R.string.picker_loading), Modifier.padding(start = Spacing.l))
            }
            return@Column
        }
        picker.error?.let {
            StatusPill(
                Status.Error,
                stringResource(R.string.picker_fetch_failed, it),
                Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            placeholder = { Text(pluralStringResource(R.plurals.picker_search, picker.items.size, picker.items.size)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
        )
        Row(Modifier.padding(horizontal = Spacing.s)) {
            TextButton(onClick = {
                onPickAll(shown.map { it.modelId }, true)
            }) { Text(stringResource(R.string.picker_select_all)) }
            TextButton(onClick = {
                onPickAll(shown.map { it.modelId }, false)
            }) { Text(stringResource(R.string.picker_select_none)) }
        }
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 560.dp)) {
            items(shown, key = { it.modelId }) { item ->
                val checked = item.modelId in picker.selected
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                            Text(
                                metaLine(item.modelId, item.info.contextWindow, item.info.pricing),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                CapabilityTags(item.info.capabilities)
                                if (item.existing == null) Tag(stringResource(R.string.picker_new))
                                if (!item.listedByProvider) Tag(stringResource(R.string.models_missing))
                            }
                        }
                    },
                    modifier = Modifier.clickable { onToggle(item.modelId) }
                ) { Text(item.info.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        HorizontalDivider()
        Button(
            onClick = onApply,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
        ) {
            Text(pluralStringResource(R.plurals.picker_apply, picker.selected.size, picker.selected.size))
        }
    }
}

@Composable
private fun AddModelDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.models_add_manual)) },
        text = {
            OutlinedTextField(
                value = id,
                onValueChange = { id = it },
                label = { Text(stringResource(R.string.model_id)) },
                supportingText = { Text(stringResource(R.string.models_add_manual_hint)) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onAdd(id) }, enabled = id.isNotBlank()) { Text(stringResource(R.string.action_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Edits what Cupcake knows about a model. User edits are never overwritten by a later fetch. */
@Composable
fun ModelEditorDialog(model: ModelConfig, onSave: (ModelConfig) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(model.displayName) }
    var context by rememberSaveable { mutableStateOf(model.contextWindow?.toString().orEmpty()) }
    var maxOut by rememberSaveable { mutableStateOf(model.maxOutputTokens?.toString().orEmpty()) }
    var priceIn by rememberSaveable { mutableStateOf(model.pricing?.inputPerMTok?.toString().orEmpty()) }
    var priceOut by rememberSaveable { mutableStateOf(model.pricing?.outputPerMTok?.toString().orEmpty()) }
    var vision by rememberSaveable { mutableStateOf(model.capabilities.vision) }
    var reasoning by rememberSaveable { mutableStateOf(model.capabilities.reasoning) }
    var tools by rememberSaveable { mutableStateOf(model.capabilities.tools) }
    val countsOk = listOf(context, maxOut).all { it.isEmpty() || (it.toIntOrNull() ?: 0) > 0 }
    val pricesOk = listOf(priceIn, priceOut).all { it.isEmpty() || (it.toDoubleOrNull() ?: -1.0) >= 0 }
    val valid = name.isNotBlank() && countsOk && pricesOk
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.model_editor_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Text(
                    model.modelId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(name, {
                    name = it
                }, label = { Text(stringResource(R.string.model_display_name)) }, singleLine = true)
                NumberField(context, { context = it }, stringResource(R.string.model_context))
                NumberField(maxOut, { maxOut = it }, stringResource(R.string.model_max_output))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    NumberField(priceIn, {
                        priceIn = it
                    }, stringResource(R.string.model_price_in), Modifier.weight(1f), decimal = true)
                    NumberField(priceOut, {
                        priceOut = it
                    }, stringResource(R.string.model_price_out), Modifier.weight(1f), decimal = true)
                }
                CapabilityToggle(stringResource(R.string.cap_vision), vision) { vision = it }
                CapabilityToggle(stringResource(R.string.cap_reasoning), reasoning) { reasoning = it }
                CapabilityToggle(stringResource(R.string.cap_tools), tools) { tools = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val pricing =
                    if (priceIn.isEmpty() && priceOut.isEmpty()) {
                        model.pricing?.copy(inputPerMTok = null, outputPerMTok = null)?.takeIf { it != ModelPricing() }
                    } else {
                        (model.pricing ?: ModelPricing()).copy(
                            inputPerMTok = priceIn.toDoubleOrNull(),
                            outputPerMTok = priceOut.toDoubleOrNull()
                        )
                    }
                onSave(
                    model.copy(
                        displayName = name.trim(),
                        contextWindow = context.toIntOrNull(),
                        maxOutputTokens = maxOut.toIntOrNull(),
                        pricing = pricing,
                        capabilities = model.capabilities.copy(vision = vision, reasoning = reasoning, tools = tools)
                    )
                )
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun NumberField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValue(v.filter { it.isDigit() || (decimal && it == '.') }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
private fun CapabilityToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 48.dp)
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
