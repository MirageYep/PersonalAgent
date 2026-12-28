package io.github.mirageyep.personalagent.feature.lock

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.ui.AppLock
import io.github.mirageyep.personalagent.core.ui.LockAnswer
import io.github.mirageyep.personalagent.core.ui.LockCheck
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LockUiState(
    /** Why the last check failed, in Android's words. */
    val problem: String? = null,
    /** The lock is on, but the phone has no screen lock any more. */
    val gone: Boolean = false,
    /** The lock cannot be turned on yet. */
    val needsScreenLock: Boolean = false
)

/** The lock screen, and the page that turns the lock on and off. */
@HiltViewModel
class LockViewModel
@Inject
constructor(
    private val lock: AppLock,
    private val check: LockCheck,
    private val settings: SettingsRepository
) : ViewModel() {
    private val _state = MutableStateFlow(LockUiState())
    val state: StateFlow<LockUiState> = _state.asStateFlow()

    /** Null until read. */
    val appSettings: StateFlow<AppSettings?> = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var asking: Job? = null

    /** Opens Android's prompt. A prompt of an activity that is gone after a rotation gives way to the new one. */
    fun unlock(activity: Activity, title: String) {
        if (!check.possible()) {
            asking?.cancel()
            _state.value = LockUiState(gone = true)
        } else {
            ask(activity, title) { lock.opened() }
        }
    }

    /** Both ways need a check: the first proves that it works, and the second keeps out whoever holds the open app. */
    fun setOn(on: Boolean, activity: Activity, title: String) {
        if (!check.possible()) {
            // Without a screen lock on the phone nobody can pass a check, so turning it off must work as it is.
            if (on) _state.update { it.copy(needsScreenLock = true) } else removeLock()
        } else {
            ask(activity, title) { settings.update { it.copy(appLock = on) } }
        }
    }

    private fun ask(activity: Activity, title: String, onPassed: suspend () -> Unit) {
        asking?.cancel()
        _state.value = LockUiState()
        asking =
            viewModelScope.launch {
                when (val answer = check.ask(activity, title)) {
                    LockAnswer.Passed -> onPassed()
                    LockAnswer.Dismissed -> Unit
                    is LockAnswer.Failed -> _state.value = LockUiState(problem = answer.message)
                }
            }
    }

    /** Only somebody who knew the screen lock could remove it from the phone. */
    fun removeLock() {
        if (check.possible()) {
            _state.value = LockUiState()
            return
        }
        viewModelScope.launch {
            settings.update { it.copy(appLock = false) }
            lock.opened()
        }
    }

    fun setAfter(minutes: Int) = viewModelScope.launch { settings.update { it.copy(appLockAfter = minutes) } }

    fun setHideDetails(on: Boolean) = viewModelScope.launch { settings.update { it.copy(lockNotifications = on) } }

    fun dismissScreenLock() = _state.update { it.copy(needsScreenLock = false) }
}
