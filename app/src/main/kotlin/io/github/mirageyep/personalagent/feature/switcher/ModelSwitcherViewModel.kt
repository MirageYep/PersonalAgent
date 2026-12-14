package io.github.mirageyep.personalagent.feature.switcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SwitcherModel(
    /** Model ref: the saved model row id. */
    val ref: String,
    val name: String,
    val modelId: String,
    val providerName: String,
    val capabilities: ModelCapabilities,
    val contextWindow: Int?,
    val pricing: ModelPricing?
)

data class SwitcherGroup(val providerId: String, val providerName: String, val models: List<SwitcherModel>)

data class SwitcherUiState(
    val loading: Boolean = true,
    val activeRef: String? = null,
    val favorites: List<SwitcherModel> = emptyList(),
    val recents: List<SwitcherModel> = emptyList(),
    val groups: List<SwitcherGroup> = emptyList(),
    /** Efforts the active model accepts; empty hides the selector. */
    val efforts: List<ReasoningEffort> = emptyList(),
    /** Null means "model default". */
    val effort: ReasoningEffort? = null,
    /** Threads arrive in Phase 5; until then only the global default can change. */
    val canApplyToThread: Boolean = false
) {
    val isEmpty: Boolean get() = !loading && groups.isEmpty()
}

@HiltViewModel
class ModelSwitcherViewModel
@Inject
constructor(
    providers: ProviderRepository,
    models: ModelRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    val state: StateFlow<SwitcherUiState> =
        combine(providers.observeProviders(), models.observeModels(), settings.settings) { ps, ms, s ->
            val enabledProviders = ps.filter { it.enabled }.sortedBy { it.sortOrder }
            val byRef = LinkedHashMap<String, SwitcherModel>()
            val groups =
                enabledProviders.mapNotNull { p ->
                    val list =
                        ms.filter { it.providerId == p.id && it.enabled }.sortedBy { it.sortOrder }.map { m ->
                            SwitcherModel(
                                m.id,
                                m.displayName,
                                m.modelId,
                                p.name,
                                m.capabilities,
                                m.contextWindow,
                                m.pricing
                            ).also {
                                byRef[m.id] =
                                    it
                            }
                        }
                    list.takeIf { it.isNotEmpty() }?.let { SwitcherGroup(p.id, p.name, it) }
                }
            val favorites = ms.filter {
                it.favorite && it.id in byRef
            }.sortedBy { it.displayName.lowercase() }.mapNotNull { byRef[it.id] }
            val active = ms.firstOrNull { it.id == s.activeModelRef && it.id in byRef }
            SwitcherUiState(
                loading = false,
                activeRef = active?.id,
                favorites = favorites,
                recents = s.recentModelRefs.mapNotNull { byRef[it] },
                groups = groups,
                efforts = active?.capabilities?.reasoningEfforts.orEmpty(),
                effort = s.defaultEffort
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwitcherUiState())

    fun select(ref: String) = viewModelScope.launch { settings.update { it.withActiveModel(ref) } }

    fun setEffort(effort: ReasoningEffort?) = viewModelScope.launch {
        settings.update { it.copy(defaultEffort = effort) }
    }
}
