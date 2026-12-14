package io.github.mirageyep.personalagent.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class AppUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val secureScreen: Boolean = false,
    /** Nothing is set up: a fresh install, or everything was deleted. */
    val fresh: Boolean = false
)

/** What the whole window needs: appearance, the secure screen setting and whether to show the first-run steps. */
@HiltViewModel
class AppViewModel
@Inject
constructor(
    settings: SettingsRepository,
    providers: ProviderRepository,
    conversations: ConversationRepository
) : ViewModel() {
    /** Null until read; the splash screen stays up until then. */
    val state: StateFlow<AppUiState?> =
        combine(
            settings.settings,
            providers.observeProviders(),
            conversations.observeConversations(archived = false),
            conversations.observeConversations(archived = true)
        ) { s, ps, active, archived ->
            AppUiState(
                themeMode = s.themeMode,
                dynamicColor = s.dynamicColor,
                secureScreen = s.secureScreen,
                fresh = !s.onboardingDone && ps.isEmpty() && active.isEmpty() && archived.isEmpty()
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
