package io.github.mirageyep.personalagent.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodaySettingsState(val loading: Boolean = true, val journal: Boolean = false)

@HiltViewModel
class TodaySettingsViewModel
@Inject
constructor(settings: SettingsRepository, private val journal: Journal) :
    ViewModel() {
    val state: StateFlow<TodaySettingsState> =
        settings.settings.map { TodaySettingsState(loading = false, journal = it.journal) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodaySettingsState())

    /** [title] is for a journal that has to be made first. */
    fun setJournal(on: Boolean, title: String) {
        viewModelScope.launch { journal.setOn(on, title) }
    }
}
