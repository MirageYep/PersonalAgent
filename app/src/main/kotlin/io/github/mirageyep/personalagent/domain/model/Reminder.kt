package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import kotlinx.serialization.Serializable

/**
 * PENDING waits for its alarm; FIRED was shown; MISSED was due while notifications were off (shown on the Tasks page
 * until dismissed); CANCELLED was cancelled or dismissed.
 */
enum class ReminderStatus { PENDING, FIRED, MISSED, CANCELLED }

/**
 * A reminder (PLAN §9.3.6, §9.5.2). [dueAt] is the instant (epoch milliseconds); [zoneId] is the time zone the user
 * meant, kept to show the time as it was set. Backups store it as it is: never rename a field.
 */
@Serializable
data class Reminder(
    val id: String,
    val text: String,
    val dueAt: Long,
    val zoneId: String,
    val status: ReminderStatus = ReminderStatus.PENDING,
    /** The chat that set it, if any; cleared when that chat is deleted. */
    val sourceConversationId: String? = null,
    /** The reply that set it, if any. */
    val sourceMessageId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val firedAt: Long? = null,
    /** A [Recurrence] as text: it stays PENDING, and [dueAt] moves on each time. Null: it comes once. */
    val repeat: String? = null
) {
    /** Null also for a text that this version cannot read; then the reminder comes once. */
    val recurrence: Recurrence? get() = Recurrence.parse(repeat)

    companion object {
        const val MAX_TEXT_CHARS = 200
        const val MAX_PENDING = 100
    }
}
