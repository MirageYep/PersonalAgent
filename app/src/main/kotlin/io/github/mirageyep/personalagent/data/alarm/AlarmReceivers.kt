package io.github.mirageyep.personalagent.data.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** An alarm went off: the handler of its kind runs in the app scope while the broadcast is kept alive. */
@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var handlers: Set<@JvmSuppressWildcards AlarmHandler>

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) return
        val kind = intent.getStringExtra(EXTRA_KIND) ?: return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val handler = handlers.firstOrNull { it.kind == kind } ?: return
        val pending = goAsync()
        scope.launch {
            try {
                handler.onAlarm(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ALARM = "io.github.mirageyep.personalagent.action.ALARM"
        const val EXTRA_KIND = "kind"
        const val EXTRA_ID = "id"
    }
}

/**
 * Brings alarms back after a reboot or an app update, and reschedules them when the time, the zone or the exact-alarm
 * permission changed. Only Android sends these (the receiver is not exported).
 */
@AndroidEntryPoint
class RescheduleReceiver : BroadcastReceiver() {
    @Inject lateinit var handlers: Set<@JvmSuppressWildcards AlarmHandler>

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val pending = goAsync()
        scope.launch {
            try {
                handlers.forEach { it.rescheduleAll() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        val ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
            )
    }
}
