package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.InlineButton
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.SegmentedChoice
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.provider.CodeProblem
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.ModelsCode
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.domain.provider.withCode
import io.github.mirageyep.personalagent.domain.provider.withModel

/** Of a longer list only the first ones show at once, so that the rest of the form stays within reach. */
private const val FEW = 6

/** What the code looks like, shown while there is none. */
private val ExampleCode =
    ModelsCode.write(
        listOf(ModelEntry("model-id", "", listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH), ReasoningEffort.HIGH))
    )

/**
 * The provider's models and how hard each of them can think: rows to tap, or code to write or paste. Both are the same
 * models, and the levels are exactly what is sent to the provider and what Home and the chats show.
 */
@Composable
internal fun ModelsSection(
    draft: ProviderDraft,
    showProblem: Boolean,
    onEdit: DraftEdit,
    onAdd: () -> Unit,
    onShowCode: (Boolean) -> Unit,
    /** For the text that says what is wrong with the code. */
    problemModifier: Modifier = Modifier
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionHeader(stringResource(R.string.editor_models))
        SegmentedChoice(
            options =
                listOf(
                    false to stringResource(R.string.editor_models_form),
                    true to stringResource(R.string.editor_models_code)
                ),
            selected = draft.modelsCode != null,
            onSelect = onShowCode
        )
        val code = draft.modelsCode
        if (code == null) {
            ModelRows(draft, onEdit, onAdd)
        } else {
            CodeField(code, showProblem, saved = draft.savedModels.isNotEmpty(), onEdit, problemModifier)
        }
    }
}

@Composable
private fun ModelRows(draft: ProviderDraft, onEdit: DraftEdit, onAdd: () -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    var all by remember { mutableStateOf(false) }
    val models = draft.models
    val shown = if (all || models.size <= FEW) models else models.take(FEW)
    if (models.isEmpty()) {
        Text(
            stringResource(R.string.editor_models_none),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        RowGroup {
            shown.forEach { m ->
                key(m.id) {
                    ModelRow(
                        model = m,
                        open = open == m.id,
                        onOpen = { open = if (it) m.id else null },
                        onChange = { change -> onEdit(DraftField.MODELS) { it.withModel(m.id, change) } },
                        onRemove =
                            { onEdit(DraftField.MODELS) { d -> d.copy(models = d.models.filter { it.id != m.id }) } }
                                .takeIf { draft.savedModels.none { it.id == m.id } }
                    )
                }
            }
            if (shown.size < models.size) {
                ListRow(stringResource(R.string.editor_models_all, models.size), onClick = { all = true })
            }
        }
    }
    AddModel(draft.newModelId, onEdit, onAdd = { id ->
        onAdd()
        // At the end of the list, ready for its levels.
        all = true
        open = id
    })
}

@Composable
private fun ModelRow(
    model: ModelEntry,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onChange: ((ModelEntry) -> ModelEntry) -> Unit,
    /** Null for a saved model. */
    onRemove: (() -> Unit)?
) {
    val name = model.name.ifBlank { model.id }
    ListRow(
        title = name,
        supporting = listOfNotNull(model.id.takeIf { it != name }, levelsLine(model)).joinToString("\n"),
        modifier =
            Modifier.semantics {
                val toggle = {
                    onOpen(!open)
                    true
                }
                if (open) collapse(action = toggle) else expand(action = toggle)
            },
        trailing = {
            Icon(
                painterResource(if (open) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        onClick = { onOpen(!open) }
    )
    AnimatedVisibility(open) {
        Column(Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.l)) {
            ThinkingLevelsEditor(
                levels = model.levels,
                defaultLevel = model.default,
                onLevels = { levels -> onChange { it.copy(levels = levels) } },
                onDefault = { level -> onChange { it.copy(default = level) } }
            )
            if (onRemove != null) {
                InlineButton(onClick = onRemove, modifier = Modifier.padding(top = Spacing.s)) {
                    Text(stringResource(R.string.editor_model_remove))
                }
            }
        }
    }
}

@Composable
private fun levelsLine(model: ModelEntry): String {
    val levels = model.levels.joinToString(" · ") { it.value }
    return when {
        model.levels.isEmpty() -> stringResource(R.string.model_thinking_not_set)
        model.default == null -> stringResource(R.string.models_row_levels, levels)
        else -> stringResource(R.string.models_row_levels_default, levels, model.default.value)
    }
}

/** One more model by its ID. What is in the field is also added by Save. */
@Composable
private fun AddModel(id: String, onEdit: DraftEdit, onAdd: (String) -> Unit) {
    val field = rememberLinkedTextFieldState(id, { v -> onEdit(null) { it.copy(newModelId = v) } }, saved = false)
    val typed = field.text.toString().trim()
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            state = field,
            label = { Text(stringResource(R.string.model_id)) },
            supportingText = { Text(stringResource(R.string.models_add_manual_hint)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
            onKeyboardAction = { hide -> if (typed.isEmpty()) hide() else onAdd(typed) },
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = {
            onAdd(typed)
        }, enabled = typed.isNotEmpty()) { Text(stringResource(R.string.action_add)) }
    }
}

/** Not in the saved state, like everything typed in this form. */
@Composable
private fun CodeField(
    code: String,
    showProblem: Boolean,
    saved: Boolean,
    onEdit: DraftEdit,
    problemModifier: Modifier
) {
    val problem = remember(code) { (ModelsCode.read(code) as? ModelsCode.Result.Failed)?.problem }
        .takeIf { showProblem }
    // Not below the field, as usual: while one types there, the keyboard would cover it.
    Text(
        problem?.text() ?: stringResource(R.string.editor_models_json_hint),
        style = MaterialTheme.typography.bodySmall,
        color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = problemModifier
    )
    OutlinedTextField(
        state =
            rememberLinkedTextFieldState(
                code,
                { v -> onEdit(DraftField.MODELS) { it.withCode(v) } },
                saved = false
            ),
        textStyle = CodeTextStyle,
        labelPosition = TextFieldLabelPosition.Cutout(isAlwaysMinimized = true),
        label = { Text(stringResource(R.string.editor_models_json)) },
        placeholder = { Text(ExampleCode, style = CodeTextStyle) },
        isError = problem != null,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 8, maxHeightInLines = 24),
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth()
    )
    if (saved) {
        Text(
            stringResource(R.string.editor_models_json_saved),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** What is wrong with the code, and where. */
@Composable
private fun CodeProblem.text(): String = when (kind) {
    CodeProblem.Kind.NOT_JSON ->
        if (about.isEmpty()) {
            stringResource(R.string.code_not_json)
        } else {
            stringResource(R.string.code_not_json_line, about)
        }

    CodeProblem.Kind.NOT_A_LIST -> stringResource(R.string.code_not_a_list)

    CodeProblem.Kind.UNKNOWN_FIELD -> stringResource(R.string.code_unknown_field, about)

    CodeProblem.Kind.NO_ID -> stringResource(R.string.code_no_id, about)

    CodeProblem.Kind.SAME_ID -> stringResource(R.string.code_same_id, about)

    CodeProblem.Kind.NOT_LEVELS -> stringResource(R.string.code_not_levels, about)

    CodeProblem.Kind.BAD_LEVEL -> stringResource(R.string.code_bad_level, about)

    CodeProblem.Kind.DEFAULT_NOT_LISTED -> stringResource(R.string.code_default_not_listed, about)
}
