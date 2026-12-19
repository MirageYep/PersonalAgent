package io.github.mirageyep.personalagent.domain.notify

import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.tools.ToolPreview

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

    /**
     * A chat waits for the user to allow [callId]. Shown at once when Cupcake is in the background, otherwise as soon
     * as it goes there while the call still waits.
     */
    fun approvalWaiting(conversationId: String, callId: String, threadTitle: String?, preview: ToolPreview)

    /** Decided, stopped, or the reply ended. */
    fun approvalEnded(conversationId: String)

    /** At start: nothing can be waiting in a fresh process. */
    fun cancelApprovals()

    /** "Delete everything". */
    fun cancelAll()
}
