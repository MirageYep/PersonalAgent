package io.github.mirageyep.personalagent.feature.checkins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class CheckInsState(
    val loading: Boolean = true,
    /** Null until the user saved it for the first time. */
    val reflection: ScheduledTask? = null
)

@HiltViewModel
class CheckInsViewModel
@Inject
constructor(tasks: TaskRepository) : ViewModel() {
    val state: StateFlow<CheckInsState> =
        tasks.observeTasks()
            .map { all -> CheckInsState(loading = false, all.firstOrNull { it.id == ScheduledTask.REFLECTION_ID }) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInsState())
}
