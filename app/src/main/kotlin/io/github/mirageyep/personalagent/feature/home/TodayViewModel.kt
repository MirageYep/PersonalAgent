package io.github.mirageyep.personalagent.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class TodayViewModel
@Inject
constructor(
    providers: ProviderRepository,
    models: ModelRepository,
    settings: SettingsRepository
) : ViewModel() {
    /** Display name of the default model, or null when none is usable. */
    val activeModelName: StateFlow<String?> =
        combine(providers.observeProviders(), models.observeModels(), settings.settings) { ps, ms, s ->
            val m = ms.firstOrNull { it.id == s.activeModelRef && it.enabled }
            m?.takeIf { ps.any { p -> p.id == it.providerId && p.enabled } }?.displayName
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
