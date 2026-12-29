package io.github.mirageyep.personalagent.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.feature.personas.ModelChoice
import io.github.mirageyep.personalagent.feature.personas.levelsFor
import io.github.mirageyep.personalagent.feature.personas.modelChoices
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HelperModelState(
    val models: List<ModelChoice> = emptyList(),
    val selectedRef: String? = null,
    /** The model new chats start with. */
    val defaultRef: String? = null
)

@HiltViewModel
class SettingsViewModel
@Inject
constructor(
    models: ModelRepository,
    providers: ProviderRepository,
    private val store: SettingsRepository
) : ViewModel() {
    val helper: StateFlow<HelperModelState> =
        combine(modelChoices(models, providers), store.settings) { m, s ->
            HelperModelState(m, s.utilityModelRef, s.activeModelRef)
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HelperModelState())

    /** The levels to choose the default from. */
    val levels: StateFlow<List<ReasoningEffort>> =
        combine(modelChoices(models, providers), store.settings) { m, s -> m.levelsFor(null, s.defaultEffort) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReasoningEffort.COMMON)

    /** Null until loaded. */
    val settings: StateFlow<AppSettings?> =
        store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun edit(change: (AppSettings) -> AppSettings) = viewModelScope.launch { store.update(change) }

    /** Null picks one automatically. */
    fun setHelper(ref: String?) = edit { it.copy(utilityModelRef = ref) }

    fun setDefaultModel(ref: String) = edit { it.withActiveModel(ref) }
}
