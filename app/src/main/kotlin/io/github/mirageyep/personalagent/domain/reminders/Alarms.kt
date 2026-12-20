package io.github.mirageyep.personalagent.domain.reminders

/** One alarm: its [kind] picks the [AlarmHandler], [id] the item. */
data class AlarmKey(val kind: String, val id: String)

/** Wakes Cupcake at a time (`data/alarm`): exact when Android allows it, otherwise within about an hour. */
interface AlarmScheduler {
    fun exactAllowed(): Boolean

    /** Replaces an alarm with the same key. */
    fun schedule(key: AlarmKey, atMillis: Long)

    fun cancel(key: AlarmKey)
}

/**
 * What runs when an alarm of one kind goes off. Reminders now; scheduled tasks later add kind "task" on the same
 * scheduler and receivers (PLAN §9.3.14).
 */
interface AlarmHandler {
    val kind: String

    suspend fun onAlarm(id: String)

    /** Schedules every alarm again: at app start, after a reboot or update, and when the time or zone changed. */
    suspend fun rescheduleAll()
}
