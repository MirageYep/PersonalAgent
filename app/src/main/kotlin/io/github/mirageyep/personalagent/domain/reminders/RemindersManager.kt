package io.github.mirageyep.personalagent.domain.reminders

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One-time reminders (PLAN §9.3.6). The stored status guards every change, under one lock, so an alarm and a
 * reschedule can never show the same reminder twice.
 */
@Singleton
class RemindersManager
@Inject
constructor(
    private val reminders: ReminderRepository,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val conversations: ConversationRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : AlarmHandler {
    override val kind: String = KIND

    private val lock = Mutex()

    data class Created(val reminder: Reminder, val exact: Boolean, val notificationsOn: Boolean)

    private suspend fun <T> locked(block: suspend () -> T): T = withContext(NonCancellable) {
        lock.withLock { block() }
    }

    private fun key(id: String) = AlarmKey(KIND, id)

    suspend fun create(
        text: String,
        dueAt: Instant,
        zone: ZoneId,
        conversationId: String?,
        messageId: String?
    ): Created = locked {
        val now = clock.now()
        val reminder =
            Reminder(
                id = ids.newId(),
                text = text,
                dueAt = dueAt.toEpochMilli(),
                zoneId = zone.id,
                sourceConversationId = conversationId,
                sourceMessageId = messageId,
                createdAt = now,
                updatedAt = now
            )
        reminders.save(reminder)
        alarms.schedule(key(reminder.id), reminder.dueAt)
        Created(reminder, alarms.exactAllowed(), notifier.canNotify())
    }

    suspend fun pendingCount(): Int = reminders.count(ReminderStatus.PENDING)

    /** PENDING → CANCELLED; the alarm and any notification go away. */
    suspend fun cancel(id: String) = locked {
        val r = reminders.get(id)?.takeIf { it.status == ReminderStatus.PENDING } ?: return@locked
        reminders.save(r.copy(status = ReminderStatus.CANCELLED, updatedAt = clock.now()))
        alarms.cancel(key(id))
        notifier.cancelReminder(id)
    }

    /** MISSED → CANCELLED, from the Tasks page. */
    suspend fun dismiss(id: String) = locked {
        val r = reminders.get(id)?.takeIf { it.status == ReminderStatus.MISSED } ?: return@locked
        reminders.save(r.copy(status = ReminderStatus.CANCELLED, updatedAt = clock.now()))
    }

    /** Before "Delete everything" empties the table. */
    suspend fun cancelAllAlarms() = locked {
        reminders.withStatus(ReminderStatus.PENDING).forEach { alarms.cancel(key(it.id)) }
    }

    override suspend fun onAlarm(id: String) = locked {
        val r = reminders.get(id)?.takeIf { it.status == ReminderStatus.PENDING } ?: return@locked
        val now = clock.now()
        // The clock was set back since the alarm was scheduled.
        if (r.dueAt - now > EARLY_MS) alarms.schedule(key(id), r.dueAt) else fire(r, now)
    }

    override suspend fun rescheduleAll() = locked {
        val now = clock.now()
        for (r in reminders.withStatus(ReminderStatus.PENDING)) {
            if (r.dueAt > now) alarms.schedule(key(r.id), r.dueAt) else fire(r, now)
        }
    }

    private suspend fun fire(r: Reminder, now: Long) {
        if (!notifier.canNotify()) {
            reminders.save(r.copy(status = ReminderStatus.MISSED, updatedAt = now))
            return
        }
        reminders.save(r.copy(status = ReminderStatus.FIRED, firedAt = now, updatedAt = now))
        val title = r.sourceConversationId?.let { conversations.getConversation(it)?.title }
        notifier.showReminder(r, title, late = now - r.dueAt > LATE_MS)
    }

    companion object {
        const val KIND = "reminder"

        /** An alarm this early means the clock moved back: it is scheduled again. */
        const val EARLY_MS = 60_000L

        /** A reminder that fires later than this says when it was due. */
        const val LATE_MS = 120_000L
    }
}
