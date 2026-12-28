package io.github.mirageyep.personalagent.feature.checkins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import io.github.mirageyep.personalagent.domain.schedule.QuietHours
import io.github.mirageyep.personalagent.domain.schedule.checkInTime
import io.github.mirageyep.personalagent.domain.schedule.quietHours
import io.github.mirageyep.personalagent.domain.schedule.toMinutes
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CheckInsState(
    val loading: Boolean = true,
    val checkIn: Boolean = false,
    val checkInAt: LocalTime = AppSettings().checkInTime,
    val quiet: QuietHours = AppSettings().quietHours,
    /** Null until the user saved it for the first time. */
    val reflection: ScheduledTask? = null,
    val notificationsOn: Boolean = true
)

@HiltViewModel
class CheckInsViewModel
@Inject
constructor(
    tasks: TaskRepository,
    private val settings: SettingsRepository,
    private val checkIns: CheckIns,
    private val notifier: Notifier
) : ViewModel() {
    private val notificationsOn = MutableStateFlow(notifier.canNotify())

    val state: StateFlow<CheckInsState> =
        combine(tasks.observeTasks(), settings.settings, notificationsOn) { all, s, on ->
            CheckInsState(
                loading = false,
                checkIn = s.checkIn,
                checkInAt = s.checkInTime,
                quiet = s.quietHours,
                reflection = all.firstOrNull { it.id == ScheduledTask.REFLECTION_ID },
                notificationsOn = on
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInsState())

    /** They can change while the page is open. */
    fun refreshNotifications() {
        notificationsOn.value = notifier.canNotify()
    }

    fun setCheckIn(on: Boolean) {
        viewModelScope.launch { checkIns.setOn(on) }
    }

    fun setCheckInTime(time: LocalTime) {
        viewModelScope.launch { checkIns.setTime(time) }
    }

    fun setQuiet(quiet: QuietHours) {
        viewModelScope.launch {
            settings.update { it.copy(quietFrom = quiet.from.toMinutes(), quietTo = quiet.to.toMinutes()) }
        }
    }
}
