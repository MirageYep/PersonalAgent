package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable

/**
 * PENDING waits for its alarm; FIRED was shown; MISSED was due while notifications were off (shown on the Tasks page
 * until dismissed); CANCELLED was cancelled or dismissed.
 */
enum class ReminderStatus { PENDING, FIRED, MISSED, CANCELLED }

/**
 * A one-time reminder (PLAN §9.3.6). [dueAt] is the instant (epoch milliseconds); [zoneId] is the time zone the user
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
    val firedAt: Long? = null
) {
    companion object {
        const val MAX_TEXT_CHARS = 200
        const val MAX_PENDING = 100
    }
}
