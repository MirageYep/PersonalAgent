package io.github.mirageyep.personalagent.feature.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.tools.shell.ProbeResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellProbe
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Termux's state as far as it can be told without a command; checked again when a screen resumes. */
abstract class TermuxStatusViewModel(private val shell: ShellRunner) : ViewModel() {
    private val _termux = MutableStateFlow<ShellStatus?>(null)
    val termux: StateFlow<ShellStatus?> = _termux.asStateFlow()

    fun refresh() = viewModelScope.launch { _termux.value = shell.status() }
}

@HiltViewModel
class ToolsSettingsViewModel
@Inject
constructor(
    private val settings: SettingsRepository,
    shell: ShellRunner,
    private val notifier: Notifier,
    private val alarms: AlarmScheduler
) : TermuxStatusViewModel(shell) {
    val state: StateFlow<AppSettings?> = settings.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null
    )

    private val _notificationsOn = MutableStateFlow(notifier.canNotify())
    val notificationsOn: StateFlow<Boolean> = _notificationsOn.asStateFlow()

    private val _exactAlarms = MutableStateFlow(alarms.exactAllowed())
    val exactAlarms: StateFlow<Boolean> = _exactAlarms.asStateFlow()

    fun edit(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { settings.update(transform) }

    /** Notifications and exact alarms may have been allowed in Android's settings meanwhile. */
    fun refreshPermissions() {
        _notificationsOn.value = notifier.canNotify()
        _exactAlarms.value = alarms.exactAllowed()
    }
}

@HiltViewModel
class TermuxSetupViewModel
@Inject
constructor(
    private val shell: ShellRunner,
    private val ids: IdGenerator,
    private val clock: Clock
) : TermuxStatusViewModel(shell) {
    private val _probe = MutableStateFlow<ProbeState>(ProbeState.Idle)
    val probe: StateFlow<ProbeState> = _probe.asStateFlow()

    fun test() {
        if (_probe.value == ProbeState.Running) return
        _probe.value = ProbeState.Running
        viewModelScope.launch {
            _probe.value = ProbeState.Done(ShellProbe.run(shell, ids, clock))
            refresh()
        }
    }
}

sealed interface ProbeState {
    data object Idle : ProbeState

    data object Running : ProbeState

    data class Done(val result: ProbeResult) : ProbeState
}
