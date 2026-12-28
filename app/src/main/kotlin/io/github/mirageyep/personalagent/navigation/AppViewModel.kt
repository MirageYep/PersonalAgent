package io.github.mirageyep.personalagent.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.feature.providers.ImportInbox
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class AppUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val secureScreen: Boolean = false,
    val appLock: Boolean = false,
    /** Nothing is set up: a fresh install, or everything was deleted. */
    val fresh: Boolean = false
)

/**
 * What the whole window needs: appearance, the secure screen setting, whether to show the first-run steps, and the way
 * for imported text to its page.
 */
@HiltViewModel
class AppViewModel
@Inject
constructor(
    settings: SettingsRepository,
    providers: ProviderRepository,
    conversations: ConversationRepository,
    private val inbox: ImportInbox,
    private val journal: Journal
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
                appLock = s.appLock,
                fresh = !s.onboardingDone && ps.isEmpty() && active.isEmpty() && archived.isEmpty()
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * What another app, a notification or a shortcut asked for, until [CupcakeApp] has dealt with it. A rotation keeps
     * it. It never goes into the saved state, because an import link can contain an API key.
     */
    var request by mutableStateOf<LaunchRequest?>(null)

    /** The journal's chat, which takes the answers to check-ins. Null while there is no journal. */
    suspend fun journal(title: String): String? = journal.open(title)

    /** Takes in [text] for the import page: a link, a file's contents or a paste. */
    fun receive(text: String): ImportKey = ImportKey(inbox.put(text))
}
