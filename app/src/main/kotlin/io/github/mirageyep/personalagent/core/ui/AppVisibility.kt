package io.github.mirageyep.personalagent.core.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether any of Cupcake's screens is on screen (PLAN §9.3.8). A rotation does not count as leaving. */
@Singleton
class AppVisibility
@Inject
constructor() : Application.ActivityLifecycleCallbacks {
    /** Told on the main thread before [visible] changes: a flow might come one frame too late. */
    interface Listener {
        /** The first screen starts. */
        fun onEnter()

        /** The last one stopped, and not for a rotation. */
        fun onLeave()
    }

    var listener: Listener? = null
    private var started = 0
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun register(app: Application) = app.registerActivityLifecycleCallbacks(this)

    override fun onActivityStarted(activity: Activity) {
        started++
        show(true)
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        // After a rotation the next screen starts at once, so this is not leaving. It still counts as stopped, because
        // the new screen is counted when it starts.
        if (started == 0 && activity.isChangingConfigurations) return
        show(started > 0)
    }

    private fun show(visible: Boolean) {
        if (visible == _visible.value) return
        if (visible) listener?.onEnter() else listener?.onLeave()
        _visible.value = visible
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
