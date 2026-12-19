package io.github.mirageyep.personalagent.domain.notify

import io.github.mirageyep.personalagent.domain.model.Reminder

/**
 * Notifications (PLAN §9.3.8), behind an interface so the domain stays free of Android. Channels: reminders now,
 * approvals next, and a `tasks` channel kept free for scheduled tasks.
 */
interface Notifier {
    /** Creates or renames the channels in the current language. */
    fun createChannels()

    /** The permission is granted and Cupcake's notifications are not blocked. */
    fun canNotify(): Boolean

    fun showReminder(reminder: Reminder, threadTitle: String?, late: Boolean)

    fun cancelReminder(id: String)

    /** "Delete everything". */
    fun cancelAll()
}
