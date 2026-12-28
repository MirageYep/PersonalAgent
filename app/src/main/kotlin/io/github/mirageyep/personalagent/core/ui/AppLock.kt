package io.github.mirageyep.personalagent.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.ElapsedTime
import io.github.mirageyep.personalagent.domain.lock.LockRule
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Whether Cupcake's screens may be shown (PLAN §9.6.2). A door, not a safe: nothing on the phone is encrypted by it.
 *
 * Created with the first activity, so a new process always asks. After that only [onEnter] closes it: before the screen
 * is drawn, not when a flow gets around to it. Main thread only.
 */
@Singleton
class AppLock
@Inject
constructor(
    visibility: AppVisibility,
    settings: SettingsRepository,
    private val time: ElapsedTime,
    @ApplicationScope scope: CoroutineScope
) : AppVisibility.Listener {
    enum class State { UNKNOWN, LOCKED, OPEN }

    /** [State.UNKNOWN] until the settings are read. */
    var state by mutableStateOf(State.UNKNOWN)
        private set

    private var on = false
    private var afterMinutes = 0
    private var leftAt: Long? = null

    init {
        visibility.listener = this
        scope.launch(Dispatchers.Main.immediate) {
            settings.settings.map { it.appLock to it.appLockAfter }.distinctUntilChanged().collect { (lock, after) ->
                on = lock
                afterMinutes = after
                // Turning it on closes nothing yet, the user is right here.
                if (!lock) {
                    state = State.OPEN
                } else if (state == State.UNKNOWN) {
                    state = State.LOCKED
                }
            }
        }
    }

    override fun onEnter() {
        val left = leftAt
        leftAt = null
        if (on && state == State.OPEN && left != null && LockRule.locks(left, time.now(), afterMinutes)) {
            state = State.LOCKED
        }
    }

    override fun onLeave() {
        if (state == State.OPEN) leftAt = time.now()
    }

    /** A check passed. That counts as coming in, also if the phone's prompt stopped the activity meanwhile. */
    fun opened() {
        leftAt = null
        state = State.OPEN
    }
}
