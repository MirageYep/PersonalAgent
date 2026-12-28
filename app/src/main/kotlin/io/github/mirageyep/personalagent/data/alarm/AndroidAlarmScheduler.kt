package io.github.mirageyep.personalagent.data.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import javax.inject.Inject

/**
 * Wall-clock alarms that wake the phone (PLAN §9.3.6): exact through `USE_EXACT_ALARM` (or Android 12's
 * `SCHEDULE_EXACT_ALARM`), otherwise `setAndAllowWhileIdle`, which comes within about an hour. An alarm keeps its instant
 * when the phone's time zone changes.
 */
class AndroidAlarmScheduler
@Inject
constructor(@param:ApplicationContext private val context: Context) :
    AlarmScheduler {
    private val manager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    override fun exactAllowed(): Boolean = manager.canScheduleExactAlarms()

    override fun schedule(key: AlarmKey, atMillis: Long) {
        val pending = pendingIntent(key, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (exactAllowed()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            }
        } catch (e: SecurityException) {
            // Exact alarms were revoked between the check and the call.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        }
    }

    override fun scheduleQuietly(key: AlarmKey, atMillis: Long) {
        val pending = pendingIntent(key, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        manager.setWindow(AlarmManager.RTC, atMillis, QUIET_WINDOW_MS, pending)
    }

    override fun cancel(key: AlarmKey) {
        val pending = pendingIntent(key, PendingIntent.FLAG_NO_CREATE) ?: return
        manager.cancel(pending)
        pending.cancel()
    }

    private fun pendingIntent(key: AlarmKey, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_ALARM)
            .setIdentifier("alarm/${key.kind}/${key.id}")
            .putExtra(AlarmReceiver.EXTRA_KIND, key.kind)
            .putExtra(AlarmReceiver.EXTRA_ID, key.id),
        PendingIntent.FLAG_IMMUTABLE or flags
    )

    private companion object {
        /** The shortest that Android keeps. */
        const val QUIET_WINDOW_MS = 10 * 60_000L
    }
}
