package io.github.mirageyep.personalagent.domain.notify

import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.tools.ToolPreview

/** What became of a run of a scheduled task. */
data class TaskNotice(
    val taskId: String,
    val name: String,
    /** A tap opens it, or the Tasks page when there is none. */
    val chatId: String?,
    /** The first lines of the answer; null for an incognito chat. */
    val text: String? = null,
    val failed: Boolean = false,
    /** It failed several times in a row and does not run any more. */
    val paused: Boolean = false,
    /** The user started it. Then nothing is shown while Cupcake is on screen. */
    val byHand: Boolean = false,
    /** It came in quiet hours. */
    val silent: Boolean = false,
    /** Where a tap opens the chat; null for its end. */
    val messageId: String? = null
)

/**
 * Notifications (PLAN §9.3.8), behind an interface so the domain stays free of Android. Channels: reminders, approvals,
 * the results of scheduled tasks and the daily check-in.
 */
interface Notifier {
    /** Creates or renames the channels in the current language. */
    fun createChannels()

    /** The permission is granted and Cupcake's notifications are not blocked. */
    fun canNotify(): Boolean

    /** This, [showTask] and [approvalWaiting] name nothing while the app lock hides details. */
    suspend fun showReminder(reminder: Reminder, threadTitle: String?, late: Boolean)

    fun cancelReminder(id: String)

    /** Replaces an older one of the same task. */
    suspend fun showTask(notice: TaskNotice)

    /**
     * The daily check-in with this question of `R.array.check_in_questions`. False when it was not shown, because Cupcake
     * is on screen or must not notify.
     */
    fun showCheckIn(question: Int): Boolean

    /**
     * A chat waits for the user to allow [callId]. Shown at once when Cupcake is in the background, otherwise as soon
     * as it goes there while the call still waits.
     */
    suspend fun approvalWaiting(conversationId: String, callId: String, threadTitle: String?, preview: ToolPreview)

    /** Decided, stopped, or the reply ended. */
    fun approvalEnded(conversationId: String)

    /** At start: nothing can be waiting in a fresh process. */
    fun cancelApprovals()

    /** "Delete everything". */
    fun cancelAll()
}
