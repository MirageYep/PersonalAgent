package io.github.mirageyep.personalagent.feature.usage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.pricing.PriceChange
import io.github.mirageyep.personalagent.domain.pricing.PriceCheck
import io.github.mirageyep.personalagent.domain.pricing.PriceTargets
import io.github.mirageyep.personalagent.domain.pricing.PriceUpdater
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PricesStep {
    /** Nothing was asked yet. */
    data object Ready : PricesStep

    data object Loading : PricesStep

    data object Offline : PricesStep

    /** What the lists would change. [unusable]: providers without a list the app can read. */
    data class Preview(
        val changes: List<PriceChange>,
        val unlisted: List<ModelConfig> = emptyList(),
        val unusable: List<Provider> = emptyList()
    ) : PricesStep
}

data class PricesUiState(
    /** Null before the providers are loaded. */
    val targets: PriceTargets? = null,
    val step: PricesStep = PricesStep.Ready,
    val withLimits: Boolean = false,
    /** What the user chose, by model row, where it is not the default. */
    val choices: Map<String, Boolean> = emptyMap()
) {
    private val all: List<PriceChange> get() = (step as? PricesStep.Preview)?.changes.orEmpty()

    /** The changes to show. A model that only lacks a limit is one while limits are wanted. */
    val rows: List<PriceChange> get() = all.filter { it.changesPrice || (withLimits && it.addsLimits) }
    val limitsMissing: Boolean get() = all.any { it.addsLimits }
    val chosen: List<PriceChange> get() = rows.filter { isChosen(it) }

    fun isChosen(change: PriceChange): Boolean = choices[change.model.id] ?: change.preselected
}

@HiltViewModel
class PricesViewModel
@Inject
constructor(private val updater: PriceUpdater, providers: ProviderRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(PricesUiState())
    val state: StateFlow<PricesUiState> = _state.asStateFlow()

    private val saves = Channel<Unit>(Channel.BUFFERED)

    /** Once for each save. */
    val saved = saves.receiveAsFlow()

    init {
        viewModelScope.launch {
            providers.observeProviders().collect { all -> _state.update { it.copy(targets = PriceTargets.of(all)) } }
        }
    }

    /** The only place that starts requests to models.dev. Leaving the page stops them. */
    fun load() {
        if (_state.value.step == PricesStep.Loading) return
        _state.update { it.copy(step = PricesStep.Loading, choices = emptyMap()) }
        viewModelScope.launch {
            val step =
                when (val check = updater.check()) {
                    is PriceCheck.Done -> PricesStep.Preview(check.plan.changes, check.plan.unlisted, check.unusable)
                    PriceCheck.Offline -> PricesStep.Offline
                }
            _state.update { it.copy(step = step) }
        }
    }

    fun choose(change: PriceChange, chosen: Boolean) =
        _state.update { it.copy(choices = it.choices + (change.model.id to chosen)) }

    fun setWithLimits(on: Boolean) = _state.update { it.copy(withLimits = on) }

    fun save() {
        val before = _state.value
        val preview = before.step as? PricesStep.Preview ?: return
        val chosen = before.chosen.ifEmpty { return }
        // Out of the list at once, so a second tap finds nothing to save.
        val left =
            preview.changes.mapNotNull { change ->
                when {
                    change !in chosen -> change
                    before.withLimits || !change.addsLimits -> null
                    else -> change.copy(model = change.model.copy(pricing = change.pricing))
                }
            }
        _state.update { it.copy(step = preview.copy(changes = left), choices = emptyMap()) }
        viewModelScope.launch {
            // Also when the user leaves right after the tap.
            withContext(NonCancellable) { updater.save(chosen, before.withLimits) }
            saves.send(Unit)
        }
    }
}
