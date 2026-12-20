package io.github.mirageyep.personalagent.domain.reminders

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.testConversation
import java.time.Instant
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
    private val manager =
        RemindersManager(rows, alarms, notifier, conversations, Clock { now }, IdGenerator { "r${next++}" })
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
        manager.cancelAllAlarms()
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
}
