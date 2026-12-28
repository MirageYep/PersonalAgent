package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.OptionRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.memory.MeaningTest
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.feature.chat.errorTextRes
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One embedding model that can be tapped. [cost] is for 1,000 new chats, null when the price is not known. */
data class MeaningOption(val providerId: String, val modelId: String, val name: String, val cost: Double?)

data class MeaningProvider(val id: String, val name: String, val options: List<MeaningOption>)

data class MeaningState(
    val loading: Boolean = true,
    val providers: List<MeaningProvider> = emptyList(),
    /** The provider and the model in use. */
    val chosen: Pair<String, String>? = null,
    /** Memories ready to be found, of all. */
    val ready: Pair<Int, Int>? = null,
    /** The chosen model's provider was changed or deleted. */
    val gone: Boolean = false,
    /** The provider and the model under test, or whose test failed with [problem]. */
    val tested: Pair<String, String>? = null,
    val problem: MeaningTest? = null
) {
    val testing get() = tested != null && problem == null
}

@HiltViewModel
class MeaningViewModel
@Inject
constructor(
    private val vectors: MemoryVectors,
    providers: ProviderRepository,
    private val catalog: CatalogRepository
) : ViewModel() {
    private data class Test(val model: Pair<String, String>? = null, val problem: MeaningTest? = null)

    private val test = MutableStateFlow(Test())

    val state: StateFlow<MeaningState> =
        combine(providers.observeProviders(), vectors.progress, test) { all, progress, test ->
            val presets = catalog.presets()
            val chosen = progress?.model?.let { it.providerId to it.modelId }
            val lists =
                all.filter(MemoryVectors::canHave).map { p ->
                    val known =
                        MemoryVectors.suggested(p, presets)
                            .map { MeaningOption(p.id, it.modelId, it.displayName, cost(it.pricing?.inputPerMTok)) }
                    // A model the user typed has a row of its own.
                    val typed =
                        progress?.model?.takeIf { m -> m.providerId == p.id && known.none { it.modelId == m.modelId } }
                            ?.let { MeaningOption(p.id, it.modelId, it.modelId, cost(it.inputPerMTok)) }
                    MeaningProvider(p.id, p.name, known + listOfNotNull(typed))
                }
            MeaningState(
                loading = false,
                providers = lists,
                chosen = chosen,
                ready = progress?.let { it.ready to it.total },
                gone = progress?.gone == true,
                tested = test.model,
                problem = test.problem
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeaningState())

    private fun cost(perMTok: Double?): Double? =
        perMTok?.let { it * MemoryVectors.TYPICAL_CHATS * MemoryVectors.TYPICAL_QUESTION / 1_000_000 }

    fun choose(providerId: String, modelId: String) {
        val now = test.value
        if ((now.model != null && now.problem == null) || modelId.isBlank()) return
        val model = providerId to modelId.trim()
        test.value = Test(model)
        viewModelScope.launch {
            val result = vectors.choose(model.first, model.second)
            test.value = if (result == MeaningTest.Ok) Test() else Test(model, result)
        }
    }

    fun turnOff() {
        test.value = Test()
        viewModelScope.launch { vectors.turnOff() }
    }
}

@Composable
fun MeaningRoute(onBack: () -> Unit, viewModel: MeaningViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MeaningScreen(state, onBack, viewModel::choose, viewModel::turnOff)
}

/** Which embedding model finds memories by meaning, if any. A model is tested when it is tapped. */
@Composable
fun MeaningScreen(
    state: MeaningState,
    onBack: () -> Unit,
    onChoose: (providerId: String, modelId: String) -> Unit,
    onOff: () -> Unit,
    modifier: Modifier = Modifier
) {
    var other by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.meaning_title), onBack = onBack) }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Note(stringResource(R.string.meaning_about))
            if (state.gone) Note(stringResource(R.string.meaning_gone), isError = true)
            if (state.providers.isEmpty()) Note(stringResource(R.string.meaning_none))
            RowGroup {
                OptionRow(
                    title = stringResource(R.string.meaning_off),
                    selected = state.chosen == null,
                    onClick = onOff,
                    enabled = !state.testing
                )
            }
            for (provider in state.providers) {
                RowGroup(title = provider.name) {
                    for (option in provider.options) {
                        OptionRow(
                            title = option.name,
                            supporting = supporting(option, state),
                            supportingLines = 4,
                            selected = state.chosen == option.providerId to option.modelId,
                            onClick = { onChoose(option.providerId, option.modelId) },
                            enabled = !state.testing
                        )
                    }
                    val typed = state.tested?.takeIf { (id, model) ->
                        id == provider.id && provider.options.none { it.modelId == model }
                    }
                    ListRow(
                        title = stringResource(R.string.meaning_other),
                        supporting = typed?.let { "${it.second}: ${testText(state)}" },
                        onClick = { other = provider.id }.takeIf { !state.testing }
                    )
                }
            }
        }
    }
    other?.let { providerId ->
        CupcakeSheet({ other = null }) { close ->
            OtherModelContent({ model ->
                onChoose(providerId, model)
                close()
            })
        }
    }
}

@Composable
private fun Note(text: String, isError: Boolean = false) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = Spacing.l).semantics { if (isError) liveRegion = LiveRegionMode.Polite }
)

@Composable
private fun supporting(option: MeaningOption, state: MeaningState): String? {
    val model = option.providerId to option.modelId
    if (state.tested == model) return testText(state)
    if (state.chosen == model && !state.gone && state.ready != null) {
        return stringResource(R.string.meaning_ready, state.ready.first, state.ready.second)
    }
    return when (option.cost) {
        null -> stringResource(R.string.helper_cost_unknown)
        0.0 -> null
        else -> stringResource(R.string.meaning_cost, CostCalculator.format(option.cost))
    }
}

@Composable
private fun testText(state: MeaningState): String = when (val problem = state.problem) {
    is MeaningTest.Failed -> stringResource(errorTextRes(problem.error.code))
    MeaningTest.Weak -> stringResource(R.string.meaning_weak)
    else -> stringResource(R.string.meaning_testing)
}

/** The exact id of a model we do not know. */
@Composable
fun OtherModelContent(onUse: (String) -> Unit, modifier: Modifier = Modifier) {
    val id = rememberTextFieldState()
    Column(
        modifier.fillMaxWidth().imePadding().padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        SheetTitle(stringResource(R.string.meaning_other), supporting = stringResource(R.string.meaning_other_hint))
        val row = Modifier.fillMaxWidth().padding(horizontal = Spacing.l)
        OutlinedTextField(
            state = id,
            label = { Text(stringResource(R.string.model_id)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions =
                KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            modifier = row
        )
        Button(onClick = { onUse(id.text.toString()) }, enabled = id.text.isNotBlank(), modifier = row) {
            Text(stringResource(R.string.meaning_use))
        }
    }
}
