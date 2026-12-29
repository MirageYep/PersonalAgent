package io.github.mirageyep.personalagent.feature.providers

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.keepOnly
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.feature.switcher.labelRes
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the model page edits, as typed. User edits are never overwritten by a later fetch. */
data class ModelDraft(
    val name: String,
    val context: String = "",
    val maxOutput: String = "",
    val priceIn: String = "",
    val priceOut: String = "",
    val priceCacheRead: String = "",
    val priceCacheWrite: String = "",
    val longPrompt: LongPromptPrice? = null,
    val vision: Boolean = false,
    val reasoning: Boolean = false,
    val tools: Boolean = false,
    /** Kept while Reasoning is off, so turning it back on brings them back. */
    val levels: List<ReasoningEffort> = emptyList(),
    val defaultLevel: ReasoningEffort? = null
) {
    private val countsOk get() = listOf(context, maxOutput).all { it.isEmpty() || (it.toIntOrNull() ?: 0) > 0 }
    private val pricesOk
        get() = listOf(priceIn, priceOut, priceCacheRead, priceCacheWrite).all {
            it.isEmpty() || (it.toDoubleOrNull() ?: -1.0) >= 0
        }
    val valid: Boolean get() = name.isNotBlank() && countsOk && pricesOk

    /** What is saved as the price. A price for long prompts is a multiple, so it needs both prices. */
    val pricing: ModelPricing?
        get() {
            val input = priceIn.toDoubleOrNull()
            val output = priceOut.toDoubleOrNull()
            return ModelPricing(
                inputPerMTok = input,
                outputPerMTok = output,
                cacheReadPerMTok = priceCacheRead.toDoubleOrNull(),
                cacheWritePerMTok = priceCacheWrite.toDoubleOrNull(),
                longPrompt = longPrompt?.takeIf { input != null && output != null }
            ).takeIf { it != ModelPricing() }
        }

    fun applyTo(model: ModelConfig): ModelConfig {
        val pricing = pricing
        return model.copy(
            displayName = name.trim(),
            contextWindow = context.toIntOrNull(),
            maxOutputTokens = maxOutput.toIntOrNull(),
            pricing = pricing,
            // A price the user changed is no longer the one from models.dev.
            pricingUpdatedAt = model.pricingUpdatedAt?.takeIf { pricing == model.pricing },
            capabilities =
                model.capabilities.copy(
                    vision = vision,
                    reasoning = reasoning,
                    tools = tools,
                    reasoningEfforts = levels,
                    // Offering "none" means the API takes it; leaving it out only hides it.
                    canDisableReasoning = model.capabilities.canDisableReasoning || ReasoningEffort.NONE in levels
                ),
            defaults = model.defaults.copy(reasoningEffort = defaultLevel?.takeIf { it in levels })
        )
    }

    companion object {
        fun from(model: ModelConfig) = ModelDraft(
            name = model.displayName,
            context = model.contextWindow?.toString().orEmpty(),
            maxOutput = model.maxOutputTokens?.toString().orEmpty(),
            priceIn = digits(model.pricing?.inputPerMTok),
            priceOut = digits(model.pricing?.outputPerMTok),
            priceCacheRead = digits(model.pricing?.cacheReadPerMTok),
            priceCacheWrite = digits(model.pricing?.cacheWritePerMTok),
            longPrompt = model.pricing?.longPrompt,
            vision = model.capabilities.vision,
            reasoning = model.capabilities.reasoning,
            tools = model.capabilities.tools,
            levels = model.capabilities.reasoningEfforts,
            defaultLevel = model.defaults.reasoningEffort
        )

        /** Without an exponent, which the number fields would drop: 0.0005, not 5.0E-4. */
        private fun digits(price: Double?) = price?.let { BigDecimal.valueOf(it).toPlainString() }.orEmpty()
    }
}

/** The models list's line about thinking, so that what is set, or that nothing is, shows without opening the model. */
@Composable
fun thinkingLine(caps: ModelCapabilities): String = when {
    !caps.reasoning -> stringResource(R.string.model_thinking_reasoning_off)
    caps.reasoningEfforts.isEmpty() -> stringResource(R.string.model_thinking_not_set)
    else -> stringResource(R.string.models_row_levels, caps.reasoningEfforts.joinToString(" · "))
}

data class ModelEditorUiState(
    val loading: Boolean = true,
    /** The model was deleted meanwhile. */
    val missing: Boolean = false,
    val modelId: String = "",
    val draft: ModelDraft? = null,
    val original: ModelDraft? = null,
    /** When the saved price came from models.dev. */
    val pricingUpdatedAt: Long? = null
) {
    val dirty: Boolean get() = draft != original

    /** [pricingUpdatedAt], as long as the page still shows that price. */
    val listedSince: Long? get() = pricingUpdatedAt?.takeIf { draft?.pricing == original?.pricing }
    val canSave: Boolean get() = draft != null && draft.valid && dirty
}

@HiltViewModel(assistedFactory = ModelEditorViewModel.Factory::class)
class ModelEditorViewModel
@AssistedInject
constructor(
    @Assisted private val modelRef: String,
    private val models: ModelRepository,
    private val clock: Clock
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(modelRef: String): ModelEditorViewModel
    }

    private var model: ModelConfig? = null
    private val _state = MutableStateFlow(ModelEditorUiState())
    val state: StateFlow<ModelEditorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val m = models.getModel(modelRef)
            model = m
            _state.value =
                if (m == null) {
                    ModelEditorUiState(loading = false, missing = true)
                } else {
                    val draft = ModelDraft.from(m)
                    ModelEditorUiState(
                        loading = false,
                        modelId = m.modelId,
                        draft = draft,
                        original = draft,
                        pricingUpdatedAt = m.pricingUpdatedAt
                    )
                }
        }
    }

    fun edit(change: (ModelDraft) -> ModelDraft) = _state.update { it.copy(draft = it.draft?.let(change)) }

    fun save(onSaved: () -> Unit) {
        val m = model ?: return
        val s = _state.value
        val draft = s.draft?.takeIf { s.canSave } ?: return
        viewModelScope.launch {
            val saved = draft.applyTo(m).copy(updatedAt = clock.now())
            models.saveModels(listOf(saved))
            _state.update { it.copy(original = draft, pricingUpdatedAt = saved.pricingUpdatedAt) }
            onSaved()
        }
    }
}

@Composable
fun ModelEditorRoute(modelRef: String, onClose: () -> Unit) {
    val viewModel = hiltViewModel<ModelEditorViewModel, ModelEditorViewModel.Factory> { it.create(modelRef) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf(false) }
    val close = { if (state.dirty) confirmDiscard = true else onClose() }
    BackHandler(enabled = state.dirty) { confirmDiscard = true }
    ModelEditorScreen(state, onEdit = viewModel::edit, onSave = { viewModel.save(onClose) }, onClose = close)
    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.editor_discard_title),
            text = stringResource(R.string.editor_discard_body),
            confirmLabel = stringResource(R.string.action_discard),
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false },
            destructive = true
        )
    }
}

/**
 * One model's page. Thinking comes first and is always there: with Reasoning off it says so, next to the switch that
 * turns it on; with Reasoning on it lists the levels sent to the provider. Details and capabilities follow.
 */
@Composable
fun ModelEditorScreen(
    state: ModelEditorUiState,
    onEdit: ((ModelDraft) -> ModelDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val draft = state.draft
    Scaffold(
        modifier = modifier,
        topBar = {
            PaTopBar(
                title = draft?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.model_editor_title),
                onBack = onClose,
                actions = {
                    TextButton(onClick = onSave, enabled = state.canSave) { Text(stringResource(R.string.action_save)) }
                }
            )
        }
    ) { padding ->
        if (draft == null) {
            if (state.missing) {
                PageColumn(padding) { Text(stringResource(R.string.model_editor_missing)) }
            }
            return@Scaffold
        }
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Text(
                state.modelId,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ThinkingSection(draft, onEdit)
            RowGroup(title = stringResource(R.string.model_section_details)) {
                Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedTextField(
                        state = rememberLinkedTextFieldState(draft.name, { v -> onEdit { it.copy(name = v) } }),
                        label = { Text(stringResource(R.string.model_display_name)) },
                        isError = draft.name.isBlank(),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth()
                    )
                    NumberField(
                        draft.context,
                        { v -> onEdit { it.copy(context = v) } },
                        R.string.model_context,
                        help = R.string.model_context_help
                    )
                    NumberField(
                        draft.maxOutput,
                        { v -> onEdit { it.copy(maxOutput = v) } },
                        R.string.model_max_output,
                        help = R.string.model_max_output_help
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        NumberField(
                            draft.priceIn,
                            { v -> onEdit { it.copy(priceIn = v) } },
                            R.string.model_price_in,
                            Modifier.weight(1f),
                            decimal = true
                        )
                        NumberField(
                            draft.priceOut,
                            { v -> onEdit { it.copy(priceOut = v) } },
                            R.string.model_price_out,
                            Modifier.weight(1f),
                            decimal = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        NumberField(
                            draft.priceCacheRead,
                            { v -> onEdit { it.copy(priceCacheRead = v) } },
                            R.string.model_price_cache_read,
                            Modifier.weight(1f),
                            decimal = true
                        )
                        NumberField(
                            draft.priceCacheWrite,
                            { v -> onEdit { it.copy(priceCacheWrite = v) } },
                            R.string.model_price_cache_write,
                            Modifier.weight(1f),
                            decimal = true
                        )
                    }
                    Text(
                        stringResource(R.string.model_price_cache_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    draft.pricing?.longPrompt?.let { long ->
                        LongPromptLine(long, onRemove = { onEdit { it.copy(longPrompt = null) } })
                    }
                    state.listedSince?.let { at ->
                        Text(
                            stringResource(R.string.model_price_updated, mediumDate(at)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            RowGroup(title = stringResource(R.string.model_section_capabilities)) {
                SwitchRow(
                    title = stringResource(R.string.cap_vision),
                    checked = draft.vision,
                    onChange = { on -> onEdit { it.copy(vision = on) } }
                )
                SwitchRow(
                    title = stringResource(R.string.cap_tools),
                    checked = draft.tools,
                    onChange = { on -> onEdit { it.copy(tools = on) } }
                )
            }
        }
    }
}

@Composable
private fun LongPromptLine(price: LongPromptPrice, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(longPromptText(price), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onRemove) { Text(stringResource(R.string.model_price_long_remove)) }
    }
}

@Composable
private fun ThinkingSection(draft: ModelDraft, onEdit: ((ModelDraft) -> ModelDraft) -> Unit) {
    RowGroup(title = stringResource(R.string.model_section_thinking)) {
        SwitchRow(
            title = stringResource(R.string.cap_reasoning),
            supporting = stringResource(R.string.model_reasoning_summary),
            checked = draft.reasoning,
            onChange = { on -> onEdit { it.copy(reasoning = on) } }
        )
        val inset = Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.l)
        if (!draft.reasoning) {
            Notice(stringResource(R.string.model_reasoning_off), inset)
        } else {
            if (draft.levels.isEmpty()) Notice(stringResource(R.string.model_levels_empty), inset)
            ThinkingLevelsEditor(
                levels = draft.levels,
                defaultLevel = draft.defaultLevel,
                onLevels = { list -> onEdit { it.copy(levels = list) } },
                onDefault = { level -> onEdit { it.copy(defaultLevel = level) } },
                modifier = inset
            )
        }
    }
}

@Composable
private fun Notice(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Icon(
            painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The thinking levels a model takes, exactly as they are sent to the provider ("low", "high", "xhigh", "max", "auto"
 * or the provider's own value), and the one it uses when nothing else is chosen. Models differ: the composer offers
 * exactly the levels picked here.
 */
@Composable
fun ThinkingLevelsEditor(
    levels: List<ReasoningEffort>,
    defaultLevel: ReasoningEffort?,
    onLevels: (List<ReasoningEffort>) -> Unit,
    onDefault: (ReasoningEffort?) -> Unit,
    modifier: Modifier = Modifier
) {
    var other by rememberSaveable { mutableStateOf("") }
    val parsed = ReasoningEffort.of(other)
    val canAdd = parsed != null && parsed !in levels

    fun toggle(level: ReasoningEffort) {
        if (level in levels) {
            onLevels(levels - level)
            if (defaultLevel == level) onDefault(null)
        } else {
            onLevels((levels + level).sorted())
        }
    }

    fun add() {
        if (canAdd) toggle(parsed)
        other = ""
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.model_levels), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.model_levels_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            (ReasoningEffort.COMMON + levels.filter { it !in ReasoningEffort.COMMON }).forEach { level ->
                val word = level.labelRes()?.let { stringResource(it) }
                FilterChip(
                    selected = level in levels,
                    onClick = { toggle(level) },
                    label = { Text(level.value) },
                    modifier = Modifier.semantics {
                        contentDescription = listOfNotNull(level.value, word).joinToString()
                    }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = other,
                onValueChange = { other = it.take(ReasoningEffort.MAX_LENGTH) },
                label = { Text(stringResource(R.string.model_level_other)) },
                isError = other.isNotBlank() && parsed == null,
                supportingText = {
                    Text(
                        stringResource(
                            if (other.isNotBlank() && parsed == null) {
                                R.string.model_level_invalid
                            } else {
                                R.string.model_level_other_hint
                            }
                        )
                    )
                },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = ::add, enabled = canAdd) { Text(stringResource(R.string.action_add)) }
        }
        if (levels.isNotEmpty()) {
            Text(
                stringResource(R.string.model_default_level),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = Spacing.s)
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ChoiceChip(stringResource(R.string.model_default_level_api), defaultLevel == null, { onDefault(null) })
                levels.forEach { level -> ChoiceChip(level.value, defaultLevel == level, { onDefault(level) }) }
            }
        }
    }
}

private val Digits = keepOnly(Char::isDigit)
private val DigitsAndPoint = keepOnly { it.isDigit() || it == '.' }

@Composable
private fun NumberField(
    value: String,
    onValue: (String) -> Unit,
    label: Int,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    @StringRes help: Int? = null
) {
    OutlinedTextField(
        state = rememberLinkedTextFieldState(value, onValue),
        label = { Text(stringResource(label)) },
        supportingText = help?.let { { Text(stringResource(it)) } },
        inputTransformation = if (decimal) DigitsAndPoint else Digits,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.fillMaxWidth()
    )
}
