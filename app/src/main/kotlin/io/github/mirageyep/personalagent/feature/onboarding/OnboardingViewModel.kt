package io.github.mirageyep.personalagent.feature.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OnboardingStep { WELCOME, CONNECT, ABOUT }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val presets: List<ProviderPreset> = emptyList(),
    /** Names of the providers added so far. */
    val connected: List<String> = emptyList(),
    val defaultModel: String? = null,
    val profile: UserProfile = UserProfile()
)

@HiltViewModel
class OnboardingViewModel
@Inject
constructor(
    saved: SavedStateHandle,
    catalog: CatalogRepository,
    providers: ProviderRepository,
    models: ModelRepository,
    private val settings: SettingsRepository,
    private val profiles: ProfileRepository
) : ViewModel() {
    private val step = saved.getMutableStateFlow("step", OnboardingStep.WELCOME.name)

    // Held here while typing; the store is only written to.
    private val profile = MutableStateFlow(UserProfile())
    private val presets = flow { emit(runCatching { catalog.presets().presets }.getOrDefault(emptyList())) }

    val state: StateFlow<OnboardingUiState> =
        combine(
            step,
            presets,
            providers.observeProviders(),
            combine(models.observeModels(), settings.settings) { ms, s ->
                ms.firstOrNull { it.id == s.activeModelRef }?.displayName
            },
            profile
        ) { current, pr, ps, model, me ->
            OnboardingUiState(
                step = OnboardingStep.valueOf(current),
                presets = pr.filterNot { it.hidden },
                connected = ps.map { it.name },
                defaultModel = model,
                profile = me
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnboardingUiState())

    init {
        viewModelScope.launch { profile.value = profiles.profile.first() }
    }

    fun next() = move(1)

    fun back() = move(-1)

    private fun move(by: Int) {
        val target = OnboardingStep.valueOf(step.value).ordinal + by
        step.value = OnboardingStep.entries[target.coerceIn(OnboardingStep.entries.indices)].name
    }

    fun changeProfile(transform: (UserProfile) -> UserProfile) {
        val new = transform(profile.value)
        profile.value = new
        save { profiles.update { new } }
    }

    /** Also when skipped: the steps are not shown again, and everything in them is in Settings. */
    fun finish() = save { settings.update { it.copy(onboardingDone = true) } }

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { block() } }
    }
}
