package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.testing.ChatWorld
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The daily question, and every reason for it to stay silent (PLAN §9.5.2). */
class CheckInsTest {
    private lateinit var w: ChatWorld
    private var zone = ZoneId.of("Europe/Berlin")
    private var now = 0L

    private fun setClock(local: String) {
        now = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()
    }

    /** At noon; it is on and comes at 20:00. */
    private fun checkInTest(block: suspend TestScope.() -> Unit) = runTest {
        setClock("2026-12-28T12:00")
        w = ChatWorld(this) { now }
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        w.checkIns.setOn(true)
        block()
    }

    private val alarm: String?
        get() = w.alarms.alarms[AlarmKey(CheckIns.KIND, "daily")]
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() }

    /** How many questions came, the last alarm included. */
    private suspend fun ringAt(local: String): Int {
        setClock(local)
        w.checkIns.onAlarm("daily")
        return w.notifier.questions.size
    }

    private suspend fun write(text: String = "Hello", taskId: String? = null) =
        w.coordinator.startConversation(text, taskId = taskId).also { w.coordinator.awaitReply(it) }

    private fun question(day: String) = (LocalDate.parse(day).toEpochDay() % 10).toInt()

    @Test
    fun `it is off until the user turns it on, and off again without an alarm`() = checkInTest {
        assertThat(alarm).isEqualTo("2026-12-28T20:00")
        w.checkIns.setOn(false)
        assertThat(alarm).isNull()
        w.checkIns.rescheduleAll()
        assertThat(alarm).isNull()
        // An alarm that was already on its way.
        assertThat(ringAt("2026-12-28T20:00")).isEqualTo(0)
        assertThat(alarm).isNull()
        assertThat(ChatWorld(this) { now }.settings.settings.value.checkIn).isFalse()
    }

    @Test
    fun `each day brings the next question at the same time of the clock`() = checkInTest {
        ringAt("2026-12-28T20:00")
        assertThat(alarm).isEqualTo("2026-12-29T20:00")
        ringAt("2026-12-29T20:00:01")
        assertThat(w.notifier.questions).containsExactly(question("2026-12-28"), question("2026-12-29")).inOrder()
        assertThat(w.gateway.streamed).isEmpty()
        assertThat(w.gateway.completed).isEmpty()

        // After a flight it is 20:00 there.
        zone = ZoneId.of("America/New_York")
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        setClock("2026-12-30T09:00")
        w.checkIns.rescheduleAll()
        assertThat(alarm).isEqualTo("2026-12-30T20:00")
        w.checkIns.cancelAll()
        assertThat(alarm).isNull()
    }

    @Test
    fun `none in quiet hours`() = checkInTest {
        w.checkIns.setTime(LocalTime.of(22, 0))
        assertThat(alarm).isEqualTo("2026-12-28T22:00")
        assertThat(ringAt("2026-12-28T22:00")).isEqualTo(0)
        assertThat(alarm).isEqualTo("2026-12-29T22:00")
        w.settings.update { it.copy(quietFrom = 0, quietTo = 0) }
        assertThat(ringAt("2026-12-29T22:00")).isEqualTo(1)
    }

    @Test
    fun `none on a day the user has written, which a task's prompt is not`() = checkInTest {
        val chat = write("Find good news.", taskId = "news")
        assertThat(ringAt("2026-12-28T20:00")).isEqualTo(1)
        setClock("2026-12-29T00:05")
        w.coordinator.send(chat, "More of it!")
        w.coordinator.awaitReply(chat)
        assertThat(ringAt("2026-12-29T20:00")).isEqualTo(1)
        assertThat(ringAt("2026-12-30T20:00")).isEqualTo(2)
    }

    @Test
    fun `none while Cupcake is on screen or must not notify, and that is not a question without an answer`() =
        checkInTest {
            w.notifier.onScreen = true
            repeat(4) { assertThat(ringAt("2026-12-2${it + 1}T20:00")).isEqualTo(0) }
            w.notifier.onScreen = false
            w.notifier.allowed = false
            assertThat(ringAt("2026-12-28T20:00")).isEqualTo(0)
            assertThat(w.settings.settings.value.checkInUnanswered).isEqualTo(0)
            w.notifier.allowed = true
            assertThat(ringAt("2026-12-29T20:00")).isEqualTo(1)
        }

    @Test
    fun `none more than two hours late, and a missed one is not made up for`() = checkInTest {
        w.settings.update { it.copy(quietFrom = 0, quietTo = 0) }
        assertThat(ringAt("2026-12-28T22:00:01")).isEqualTo(0)
        assertThat(ringAt("2026-12-29T22:00")).isEqualTo(1)
        // The phone was off at 20:00.
        setClock("2026-12-30T20:30")
        w.checkIns.rescheduleAll()
        assertThat(w.notifier.questions).hasSize(1)
        assertThat(alarm).isEqualTo("2026-12-31T20:00")
    }

    @Test
    fun `after three questions without a word none comes until the user writes again`() = checkInTest {
        for (day in 28..30) ringAt("2026-12-${day}T20:00")
        assertThat(ringAt("2026-12-31T20:00")).isEqualTo(3)
        assertThat(ringAt("2027-01-05T20:00")).isEqualTo(3)
        assertThat(alarm).isEqualTo("2027-01-06T20:00")
        setClock("2027-01-06T09:00")
        write()
        assertThat(ringAt("2027-01-06T20:00")).isEqualTo(3)
        for (day in 10..13) ringAt("2027-01-${day}T20:00")
        assertThat(w.notifier.questions).hasSize(6)
    }

    @Test
    fun `turning it on again or a new time starts over, also on the same day`() = checkInTest {
        for (day in 28..30) ringAt("2026-12-${day}T20:00")
        w.checkIns.setTime(LocalTime.of(20, 10))
        assertThat(alarm).isEqualTo("2026-12-30T20:10")
        assertThat(ringAt("2026-12-30T20:10")).isEqualTo(4)
        ringAt("2026-12-31T20:10")
        ringAt("2027-01-01T20:10")
        assertThat(ringAt("2027-01-02T20:10")).isEqualTo(6)
        w.checkIns.setOn(false)
        w.checkIns.setOn(true)
        assertThat(ringAt("2027-01-03T20:10")).isEqualTo(7)
    }

    @Test
    fun `one that comes after midnight is still the question of the day before`() = checkInTest {
        w.settings.update { it.copy(quietFrom = 0, quietTo = 0) }
        w.checkIns.setTime(LocalTime.of(23, 30))
        ringAt("2026-12-29T00:10")
        assertThat(w.notifier.questions).containsExactly(question("2026-12-28"))
        assertThat(alarm).isEqualTo("2026-12-29T23:30")
        assertThat(ringAt("2026-12-29T23:30")).isEqualTo(2)
    }

    @Test
    fun `the clock can go back without a second question, and a wrong year does not stop it`() = checkInTest {
        ringAt("2026-12-28T20:00:01")
        setClock("2026-12-28T19:00")
        w.checkIns.rescheduleAll()
        assertThat(alarm).isEqualTo("2026-12-28T20:00")
        assertThat(ringAt("2026-12-28T20:00")).isEqualTo(1)
        // Six hours later it is 20:00 in New York.
        zone = ZoneId.of("America/New_York")
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        assertThat(ringAt("2026-12-28T20:00")).isEqualTo(1)

        repeat(3) { ringAt("2030-01-0${it + 1}T20:00") }
        assertThat(w.notifier.questions).hasSize(3)
        for (day in 29..31) ringAt("2026-12-${day}T20:00")
        assertThat(w.notifier.questions).hasSize(6)
    }
}
