package io.github.mirageyep.personalagent.data.widget

import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The widget to write from the home screen. Never rename this class: Android would remove every widget that is placed.
 */
@AndroidEntryPoint
class WriteWidget : AppWidgetProvider() {
    @Inject lateinit var widgets: Widgets

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        // Hilt injects there.
        super.onReceive(context, intent)
        drawFor(this, widgets, scope)
    }
}

/** The widget "My day". Never rename this class: Android would remove every widget that is placed. */
@AndroidEntryPoint
class DayWidget : AppWidgetProvider() {
    @Inject lateinit var widgets: Widgets

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        drawFor(this, widgets, scope)
    }
}

/**
 * Added, removed, resized or asked for by Android: all of it means a new drawing. Not in `onUpdate` and `onEnabled`:
 * both can come in one broadcast, and only the first `goAsync` counts.
 */
private fun drawFor(receiver: BroadcastReceiver, widgets: Widgets, scope: CoroutineScope) {
    val pending = receiver.goAsync()
    scope.launch {
        try {
            widgets.draw()
        } finally {
            pending?.finish()
        }
    }
}
