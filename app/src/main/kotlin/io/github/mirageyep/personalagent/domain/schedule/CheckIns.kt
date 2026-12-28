package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One short question a day, if the user turned it on (PLAN §9.5.2). The questions are fixed texts of the app, so nothing
 * is sent and it costs nothing. Rather than be a bother it stays silent, and a question that did not come is not made up
 * for: an alarm looks only at the time that has just come.
 */
@Singleton
class CheckIns
@Inject
constructor(
    private val settings: SettingsRepository,
    private val conversations: ConversationRepository,
    private val profile: ProfileRepository,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val clock: Clock
) : AlarmHandler {
    override val kind: String = KIND

    private val key = AlarmKey(KIND, "daily")

    private val lock = Mutex()

    private suspend fun locked(block: suspend () -> Unit) = withContext(NonCancellable) {
        lock.withLock { block() }
    }

    private suspend fun zone() = PromptBuilder.zone(profile.profile.first())

    suspend fun setOn(on: Boolean) = change { it.copy(checkIn = on) }

    suspend fun setTime(time: LocalTime) = change { it.copy(checkInAt = time.toMinutes()) }

    /** A change by hand starts over, so that a new time can bring a question on the same day. */
    private suspend fun change(transform: (AppSettings) -> AppSettings) = locked {
        settings.update { transform(it).copy(checkInShownAt = null, checkInUnanswered = 0) }
        plan()
    }

    override suspend fun onAlarm(id: String) = locked {
        ask()
        plan()
    }

    override suspend fun rescheduleAll() = locked { plan() }

    override suspend fun cancelAll() = locked { alarms.cancel(key) }

    private suspend fun plan() {
        val s = settings.settings.first()
        if (!s.checkIn) return alarms.cancel(key)
        alarms.schedule(key, Recurrence.daily(s.checkInTime).next(now(), zone()).toEpochMilli())
    }

    private suspend fun ask() {
        val s = settings.settings.first()
        if (!s.checkIn) return
        val now = now()
        val zone = zone()
        val daily = Recurrence.daily(s.checkInTime)
        val today = now.atZone(zone).toLocalDate()
        // Shortly after midnight it may still be the question of the day before.
        val day = if (daily.on(today, zone) <= now) today else today.minusDays(1)
        val shown = s.checkInShownAt?.let(Instant::ofEpochMilli)
        val written = conversations.lastWrittenAt(until = now.toEpochMilli())?.let(Instant::ofEpochMilli)
        val unanswered =
            // It is in the future when the clock was wrong at the time.
            if (shown == null || shown > now || (written != null && written > shown)) 0 else s.checkInUnanswered
        val silent =
            now > daily.on(day, zone) + MAX_LATE ||
                now.atZone(zone).toLocalTime() in s.quietHours ||
                (written != null && written >= day.atStartOfDay(zone).toInstant()) ||
                (shown != null && Duration.between(shown, now).abs() < MIN_GAP) ||
                unanswered >= MAX_UNANSWERED
        if (silent || !notifier.showCheckIn(question(day.toEpochDay()))) return
        settings.update { it.copy(checkInShownAt = now.toEpochMilli(), checkInUnanswered = unanswered + 1) }
    }

    private fun question(epochDay: Long) = Math.floorMod(epochDay, QUESTIONS.toLong()).toInt()

    private fun now(): Instant = Instant.ofEpochMilli(clock.now())

    companion object {
        const val KIND = "checkin"

        /** How many questions `R.array.check_in_questions` has; they come in turn. */
        const val QUESTIONS = 10

        private val MAX_LATE = Duration.ofHours(2)

        /** Not twice a day because the clock was set back or the user flew west. */
        private val MIN_GAP = Duration.ofHours(12)

        /** After so many questions without a message from the user none comes until they write again. */
        private const val MAX_UNANSWERED = 3
    }
}
