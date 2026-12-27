package io.github.mirageyep.personalagent.domain.reminders

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reminders (PLAN §9.3.6, §9.5.2). The stored status guards every change, under one lock, so an alarm and a reschedule
 * can never show the same reminder twice. A repeating one stays PENDING and moves on to its next date.
 */
@Singleton
class RemindersManager
@Inject
constructor(
    private val reminders: ReminderRepository,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val conversations: ConversationRepository,
    private val profile: ProfileRepository,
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

    private suspend fun zone() = PromptBuilder.zone(profile.profile.first())

    /** With [repeat], [dueAt] is its first time. */
    suspend fun create(
        text: String,
        dueAt: Instant,
        zone: ZoneId,
        conversationId: String?,
        messageId: String?,
        repeat: Recurrence? = null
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
                updatedAt = now,
                repeat = repeat?.encode()
            )
        reminders.save(reminder)
        alarms.schedule(key(reminder.id), reminder.dueAt)
        Created(reminder, alarms.exactAllowed(), notifier.canNotify())
    }

    /** Changes one that is pending or missed; either way it is pending then. */
    suspend fun update(id: String, text: String, dueAt: Instant, zone: ZoneId, repeat: Recurrence?) = locked {
        val r = reminders.get(id)?.takeIf { it.status == ReminderStatus.PENDING || it.status == ReminderStatus.MISSED }
            ?: return@locked
        val changed =
            r.copy(
                text = text,
                dueAt = dueAt.toEpochMilli(),
                zoneId = zone.id,
                status = ReminderStatus.PENDING,
                updatedAt = clock.now(),
                repeat = repeat?.encode()
            )
        reminders.save(changed)
        alarms.schedule(key(id), changed.dueAt)
    }

    /**
     * Shows one again in [minutes], from its notification. A repeating one keeps its dates and gets a copy that comes
     * once. The copy always has the same id, so tapping twice makes one.
     */
    suspend fun snooze(id: String, minutes: Int) = locked {
        val r = reminders.get(id) ?: return@locked
        val now = clock.now()
        val again =
            when {
                r.status == ReminderStatus.FIRED -> r
                r.status != ReminderStatus.PENDING || r.recurrence == null -> return@locked
                else -> r.copy(id = r.id + COPY, repeat = null, createdAt = now)
            }.copy(status = ReminderStatus.PENDING, dueAt = now + minutes * 60_000L, updatedAt = now)
        reminders.save(again)
        alarms.schedule(key(again.id), again.dueAt)
        notifier.cancelReminder(id)
    }

    suspend fun pendingCount(): Int = reminders.count(ReminderStatus.PENDING)

    /** PENDING → CANCELLED; the alarm and any notification go away. A repeating one never comes back. */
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
        if (r.dueAt - now > EARLY_MS) alarms.schedule(key(id), r.dueAt) else fire(r, now, zone())
    }

    override suspend fun rescheduleAll() = locked {
        val now = clock.now()
        val zone = zone()
        for (stored in reminders.withStatus(ReminderStatus.PENDING)) {
            val r = here(stored, now, zone)
            if (r != stored) reminders.save(r)
            if (r.dueAt > now) alarms.schedule(key(r.id), r.dueAt) else fire(r, now, zone)
        }
    }

    /**
     * A repeating reminder keeps its date and its time of day when the zone changes; a single one keeps its instant.
     * One that waits for a later date than the next two was moved there by a wrong clock, and comes back.
     */
    private fun here(r: Reminder, now: Long, zone: ZoneId): Reminder {
        val recurrence = r.recurrence ?: return r
        val stored = Instant.ofEpochMilli(r.dueAt)
        val moved = if (r.zoneId ==
            zone.id
        ) {
            stored
        } else {
            recurrence.on(stored.atZone(zoneOr(r.zoneId, zone)).toLocalDate(), zone)
        }
        val next = recurrence.next(Instant.ofEpochMilli(now), zone)
        val due = if (moved > recurrence.next(next, zone)) next else moved
        return if (due == stored && r.zoneId == zone.id) r else r.copy(dueAt = due.toEpochMilli(), zoneId = zone.id)
    }

    private fun zoneOr(id: String, other: ZoneId) = try {
        ZoneId.of(id)
    } catch (e: DateTimeException) {
        other
    }

    private suspend fun fire(r: Reminder, now: Long, zone: ZoneId) {
        val shown = notifier.canNotify()
        val firedAt = if (shown) now else r.firedAt
        val next = r.recurrence?.next(Instant.ofEpochMilli(now), zone)?.toEpochMilli()
        val status =
            when {
                next != null -> ReminderStatus.PENDING
                shown -> ReminderStatus.FIRED
                else -> ReminderStatus.MISSED
            }
        reminders.save(
            r.copy(
                dueAt = next ?: r.dueAt,
                zoneId = if (next != null) zone.id else r.zoneId,
                status = status,
                firedAt = firedAt,
                updatedAt = now
            )
        )
        if (next != null) alarms.schedule(key(r.id), next)
        if (!shown) return
        val title = r.sourceConversationId?.let { conversations.getConversation(it)?.title }
        notifier.showReminder(r, title, late = now - r.dueAt > LATE_MS)
    }

    companion object {
        const val KIND = "reminder"

        /** An alarm this early means the clock moved back: it is scheduled again. */
        const val EARLY_MS = 60_000L

        /** A reminder that fires later than this says when it was due. */
        const val LATE_MS = 120_000L

        /** What the buttons of a notification put it off by. */
        val SNOOZE_MINUTES = listOf(10, 60)

        private const val COPY = "-later"
    }
}
