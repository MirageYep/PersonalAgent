package io.github.mirageyep.personalagent.data.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Puts a reminder off, from the buttons of its notification. */
@AndroidEntryPoint
class ReminderActionReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: RemindersManager

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SNOOZE) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)
        if (minutes !in RemindersManager.SNOOZE_MINUTES) return
        val pending = goAsync()
        scope.launch {
            try {
                reminders.snooze(id, minutes)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "io.github.mirageyep.personalagent.action.SNOOZE_REMINDER"
        const val EXTRA_ID = "id"
        const val EXTRA_MINUTES = "minutes"
    }
}
