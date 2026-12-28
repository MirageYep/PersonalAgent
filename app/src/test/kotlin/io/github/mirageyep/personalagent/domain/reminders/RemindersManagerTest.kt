package io.github.mirageyep.personalagent.domain.reminders

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.testConversation
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Test

class RemindersManagerTest {
    private var now = 1_000_000L
    private var next = 0
    private val rows = MemReminders()
    private val alarms = FakeAlarmScheduler()
    private val notifier = FakeNotifier()
    private val conversations = MemConversations()
    private val profile = MemProfile(UserProfile(timeZoneId = "Asia/Shanghai"))
    private val manager =
        RemindersManager(rows, alarms, notifier, conversations, profile, Clock { now }, IdGenerator { "r${next++}" })
    private val zone = ZoneId.of("Asia/Shanghai")

    private suspend fun create(inMs: Long, chat: String? = null) =
        manager.create("Call Mom", Instant.ofEpochMilli(now + inMs), zone, chat, "msg").reminder

    private fun key(id: String) = AlarmKey(RemindersManager.KIND, id)

    @Test
    fun `creating stores the reminder and schedules its alarm`() = runTest {
        val created = manager.create("Call Mom", Instant.ofEpochMilli(now + 60_000), zone, "c1", "m1")
        assertThat(created.exact && created.notificationsOn).isTrue()
        val r = created.reminder
        assertThat(listOf(r.status, r.zoneId, r.sourceConversationId, r.sourceMessageId))
            .containsExactly(ReminderStatus.PENDING, "Asia/Shanghai", "c1", "m1").inOrder()
        assertThat(alarms.alarms).containsExactly(key(r.id), now + 60_000)
        alarms.exact = false
        notifier.allowed = false
        val second = manager.create("Later", Instant.ofEpochMilli(now + 120_000), zone, null, null)
        assertThat(second.exact to second.notificationsOn).isEqualTo(false to false)
        assertThat(manager.pendingCount()).isEqualTo(2)
    }

    @Test
    fun `the alarm shows the reminder with its chat, once`() = runTest {
        conversations.saveConversation(testConversation("c1", 0, title = "Family"))
        val r = create(60_000, chat = "c1")
        now += 60_000
        manager.onAlarm(r.id)
        manager.onAlarm(r.id)
        assertThat(notifier.reminders.map { Triple(it.first.id, it.second, it.third) })
            .containsExactly(Triple(r.id, "Family", false))
        val fired = rows.get(r.id)!!
        assertThat(fired.status to fired.firedAt).isEqualTo(ReminderStatus.FIRED to now)
    }

    @Test
    fun `an early alarm is scheduled again, a late one says so, and blocked notifications mean missed`() = runTest {
        val early = create(10 * 60_000)
        manager.onAlarm(early.id)
        assertThat(rows.get(early.id)!!.status).isEqualTo(ReminderStatus.PENDING)
        assertThat(alarms.alarms[key(early.id)]).isEqualTo(early.dueAt)

        now += 10 * 60_000 + 5 * 60_000
        manager.onAlarm(early.id)
        assertThat(notifier.reminders.single().third).isTrue()

        val missed = create(60_000)
        notifier.allowed = false
        now += 60_000
        manager.onAlarm(missed.id)
        assertThat(rows.get(missed.id)!!.status).isEqualTo(ReminderStatus.MISSED)
        assertThat(notifier.reminders).hasSize(1)
        manager.dismiss(missed.id)
        assertThat(rows.get(missed.id)!!.status).isEqualTo(ReminderStatus.CANCELLED)
    }

    @Test
    fun `cancelling removes the alarm and the notification`() = runTest {
        val r = create(60_000)
        manager.cancel(r.id)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.CANCELLED)
        assertThat(alarms.alarms).isEmpty()
        assertThat(notifier.cancelled).containsExactly(r.id)
        // Only pending reminders can be cancelled, only missed ones dismissed.
        manager.cancel(r.id)
        manager.dismiss(r.id)
        assertThat(notifier.cancelled).hasSize(1)
    }

    @Test
    fun `rescheduling sets future alarms again and fires the ones that came due meanwhile`() = runTest {
        val future = create(60 * 60_000)
        val past = create(60_000)
        alarms.alarms.clear()
        now += 2 * 60_000
        manager.rescheduleAll()
        assertThat(alarms.alarms).containsExactly(key(future.id), future.dueAt)
        assertThat(rows.get(past.id)!!.status).isEqualTo(ReminderStatus.FIRED)
        assertThat(notifier.reminders.single().first.id).isEqualTo(past.id)
        manager.cancelAll()
        assertThat(alarms.alarms).isEmpty()
    }

    @Test
    fun `an alarm and a reschedule at the same time show the reminder once`() = runTest {
        val r = create(60_000)
        now += 60_000
        listOf(async { manager.onAlarm(r.id) }, async { manager.rescheduleAll() }, async { manager.onAlarm(r.id) })
            .awaitAll()
        assertThat(notifier.reminders).hasSize(1)
    }

    private fun at(local: String, zone: String = "Asia/Shanghai") =
        LocalDateTime.parse(local).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()

    /** A reminder that repeats from [first] on, a local time in Shanghai. */
    private suspend fun repeating(repeat: Repeat, first: String) = manager.create(
        "Water the plants",
        Instant.ofEpochMilli(at(first)),
        zone,
        null,
        null,
        repeat.from(LocalDateTime.parse(first))
    ).reminder

    @Test
    fun `a repeating reminder is shown and moves on to its next date`() = runTest {
        now = at("2026-12-26T12:00")
        val r = repeating(Repeat.WEEKLY, "2026-12-27T08:00")
        assertThat(r.repeat).isEqualTo("weekly 7 08:00")
        now = at("2026-12-27T08:00")
        manager.onAlarm(r.id)
        val moved = rows.get(r.id)!!
        assertThat(listOf(moved.status, moved.dueAt, moved.firedAt))
            .containsExactly(ReminderStatus.PENDING, at("2027-01-03T08:00"), now).inOrder()
        assertThat(alarms.alarms).containsExactly(key(r.id), at("2027-01-03T08:00"))
        // It is shown with the time it was due, and only once.
        assertThat(notifier.reminders.single().first.dueAt).isEqualTo(at("2026-12-27T08:00"))
        assertThat(notifier.reminders.single().third).isFalse()
        manager.onAlarm(r.id)
        assertThat(notifier.reminders).hasSize(1)

        manager.cancel(r.id)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.CANCELLED)
        assertThat(alarms.alarms).isEmpty()
    }

    @Test
    fun `several missed dates are shown once, and without notifications it only moves on`() = runTest {
        now = at("2026-12-26T12:00")
        val r = repeating(Repeat.DAILY, "2026-12-27T08:00")
        now = at("2026-12-30T09:00")
        manager.rescheduleAll()
        assertThat(notifier.reminders.map { it.first.id to it.third }).containsExactly(r.id to true)
        assertThat(rows.get(r.id)!!.dueAt).isEqualTo(at("2026-12-31T08:00"))

        notifier.allowed = false
        now = at("2026-12-31T08:00")
        manager.onAlarm(r.id)
        val quiet = rows.get(r.id)!!
        assertThat(quiet.status to quiet.dueAt).isEqualTo(ReminderStatus.PENDING to at("2027-01-01T08:00"))
        assertThat(quiet.firedAt).isEqualTo(at("2026-12-30T09:00"))
        assertThat(notifier.reminders).hasSize(1)
    }

    @Test
    fun `a repeating reminder keeps its time of day in a new zone, a single one its instant`() = runTest {
        now = at("2026-12-26T12:00")
        val daily = repeating(Repeat.DAILY, "2026-12-27T08:00")
        val once = manager.create("Call", Instant.ofEpochMilli(at("2026-12-28T08:00")), zone, null, null).reminder
        profile.update { it.copy(timeZoneId = "Europe/Berlin") }
        manager.rescheduleAll()
        assertThat(rows.get(once.id)!!.dueAt).isEqualTo(once.dueAt)
        val west = rows.get(daily.id)!!
        assertThat(west.dueAt to west.zoneId).isEqualTo(at("2026-12-27T08:00", "Europe/Berlin") to "Europe/Berlin")
        assertThat(alarms.alarms[key(daily.id)]).isEqualTo(west.dueAt)

        // Back east at 10:00 in Shanghai: 08:00 has passed there today, so it comes now and says that it is late.
        now = at("2026-12-27T10:00")
        profile.update { it.copy(timeZoneId = "Asia/Shanghai") }
        manager.rescheduleAll()
        assertThat(notifier.reminders.map { it.first.id to it.third }).containsExactly(daily.id to true)
        assertThat(rows.get(daily.id)!!.dueAt).isEqualTo(at("2026-12-28T08:00"))
    }

    @Test
    fun `a clock set back brings no second one that day, and one that was years ahead is made up for`() = runTest {
        now = at("2026-12-27T07:59")
        val r = repeating(Repeat.DAILY, "2026-12-27T08:00")
        now = at("2026-12-27T08:00")
        manager.onAlarm(r.id)
        now = at("2026-12-27T06:00")
        manager.rescheduleAll()
        assertThat(rows.get(r.id)!!.dueAt).isEqualTo(at("2026-12-28T08:00"))

        now = at("2030-01-01T12:00")
        manager.rescheduleAll()
        now = at("2026-12-27T12:00")
        manager.rescheduleAll()
        assertThat(rows.get(r.id)!!.dueAt).isEqualTo(at("2026-12-28T08:00"))
        assertThat(alarms.alarms[key(r.id)]).isEqualTo(at("2026-12-28T08:00"))
    }

    @Test
    fun `a single reminder that was put off comes again`() = runTest {
        val r = create(60_000)
        manager.snooze(r.id, 10) // not shown yet
        assertThat(rows.get(r.id)!!.dueAt).isEqualTo(r.dueAt)
        now += 60_000
        manager.onAlarm(r.id)
        now += 5_000
        manager.snooze(r.id, 10)
        manager.snooze(r.id, 60) // the second tap comes too late
        val again = rows.get(r.id)!!
        assertThat(again.status to again.dueAt).isEqualTo(ReminderStatus.PENDING to now + 600_000)
        assertThat(alarms.alarms[key(r.id)]).isEqualTo(now + 600_000)
        assertThat(notifier.cancelled).containsExactly(r.id)
        now += 600_000
        manager.onAlarm(r.id)
        assertThat(notifier.reminders).hasSize(2)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.FIRED)
    }

    @Test
    fun `putting off a repeating reminder leaves its dates alone and adds one copy`() = runTest {
        now = at("2026-12-26T12:00")
        val r = repeating(Repeat.DAILY, "2026-12-27T08:00")
        now = at("2026-12-27T08:00")
        manager.onAlarm(r.id)
        manager.snooze(r.id, 60)
        manager.snooze(r.id, 60)
        val copy = rows.rows.value.values.single { it.id != r.id }
        assertThat(listOf(copy.text, copy.repeat, copy.status, copy.dueAt))
            .containsExactly("Water the plants", null, ReminderStatus.PENDING, at("2026-12-27T09:00")).inOrder()
        assertThat(rows.get(r.id)!!.dueAt).isEqualTo(at("2026-12-28T08:00"))
        now = at("2026-12-27T09:00")
        manager.onAlarm(copy.id)
        assertThat(notifier.reminders.map { it.first.id }).containsExactly(r.id, copy.id).inOrder()

        manager.cancel(r.id)
        manager.snooze(r.id, 10)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.CANCELLED)
    }

    @Test
    fun `changing a reminder sets it anew, unless it was cancelled`() = runTest {
        val r = create(60_000, chat = "c1")
        val berlin = ZoneId.of("Europe/Berlin")
        manager.update(
            r.id,
            "Call Dad",
            Instant.ofEpochMilli(now + 90_000),
            berlin,
            Recurrence.parse("monthly 31 08:00")
        )
        val changed = rows.get(r.id)!!
        assertThat(changed)
            .isEqualTo(
                r.copy(
                    text = "Call Dad",
                    dueAt = now + 90_000,
                    zoneId = "Europe/Berlin",
                    repeat = "monthly 31 08:00",
                    updatedAt = now
                )
            )
        assertThat(alarms.alarms).containsExactly(key(r.id), now + 90_000)

        manager.update(r.id, "Call Dad", Instant.ofEpochMilli(now + 90_000), berlin, null)
        notifier.allowed = false
        now += 90_000
        manager.onAlarm(r.id)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.MISSED)
        manager.update(r.id, "Call Dad", Instant.ofEpochMilli(now + 60_000), berlin, null)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.PENDING)

        // It comes while the user is changing it.
        notifier.allowed = true
        now += 60_000
        manager.onAlarm(r.id)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.FIRED)
        manager.update(r.id, "Call Dad", Instant.ofEpochMilli(now + 60_000), berlin, null)
        assertThat(rows.get(r.id)!!.status).isEqualTo(ReminderStatus.PENDING)
        assertThat(alarms.alarms).containsExactly(key(r.id), now + 60_000)
        assertThat(notifier.cancelled).contains(r.id)

        manager.cancel(r.id)
        manager.update(r.id, "Too late", Instant.ofEpochMilli(now + 60_000), berlin, null)
        assertThat(rows.get(r.id)!!.text).isEqualTo("Call Dad")
    }
}
