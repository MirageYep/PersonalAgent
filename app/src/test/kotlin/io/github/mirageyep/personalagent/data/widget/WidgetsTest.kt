package io.github.mirageyep.personalagent.data.widget

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayLists
import io.github.mirageyep.personalagent.domain.widget.WidgetDay
import io.github.mirageyep.personalagent.domain.widget.WidgetKind
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemTasks
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testReminder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetsTest {
    private class Board : WidgetBoard {
        val kinds = mutableSetOf<WidgetKind>()
        val days = mutableListOf<WidgetDay>()
        val numbers = mutableListOf<WidgetDay>()
        val writes = mutableListOf<Boolean>()

        /** Runs once, in the middle of a drawing. */
        var meanwhile: () -> Unit = {}

        override fun placed(kind: WidgetKind) = kind in kinds

        override fun showWrite(wallpaper: Boolean) {
            writes += wallpaper
        }

        override fun showDay(day: WidgetDay, numbers: WidgetDay, wallpaper: Boolean) {
            days += day
            this.numbers += numbers
            meanwhile.also { meanwhile = {} }()
        }
    }

    private val board = Board()
    private val reminders = MemReminders()
    private val memories = MemMemories()
    private val profile = MemProfile(UserProfile(timeZoneId = "UTC"))
    private val settings = MemSettings(AppSettings())
    private val alarms = FakeAlarmScheduler()
    private var now = Instant.parse("2026-12-28T10:00:00Z")
    private val key = AlarmKey("widget", "day")
    private val widgets =
        Widgets(board, DayLists(reminders, MemTasks(), memories, profile), settings, alarms) { now.toEpochMilli() }

    private fun TestScope.watch() {
        backgroundScope.launch { widgets.watch() }
        runCurrent()
    }

    private suspend fun remind(text: String, inMinutes: Long) = reminders.save(
        testReminder(text, dueAt = now.plusSeconds(inMinutes * 60).toEpochMilli()).copy(text = text)
    )

    private fun lines() = (board.days.last() as WidgetDay.Lines).lines

    @Test
    fun `without a widget nothing is drawn and no alarm is set`() = runTest {
        watch()
        widgets.rescheduleAll()
        remind("Cake", 5)
        settings.update { it.copy(appLock = true) }
        runCurrent()
        assertThat(board.days).isEmpty()
        assertThat(board.writes).isEmpty()
        assertThat(alarms.quiet).isEmpty()
        assertThat(alarms.alarms).isEmpty()

        // To write from the home screen needs no day.
        board.kinds += WidgetKind.WRITE
        widgets.draw()
        assertThat(board.writes).isNotEmpty()
        assertThat(alarms.quiet).isEmpty()
    }

    @Test
    fun `a placed one follows the day until it is removed`() = runTest {
        watch()
        board.kinds += WidgetKind.DAY
        widgets.draw()
        runCurrent()
        assertThat(lines()).isEmpty()
        assertThat(alarms.quiet).containsExactly(key, Instant.parse("2026-12-29T00:00:00Z").toEpochMilli())
        remind("Cake", 5)
        runCurrent()
        assertThat((lines().single() as DayLine.Due).text).isEqualTo("Cake")

        // The quiet alarm after midnight.
        now = Instant.parse("2026-12-29T00:04:00Z")
        widgets.onAlarm("day")
        assertThat(board.days.last().day.toString()).isEqualTo("2026-12-29")
        assertThat(lines()).isEmpty()
        assertThat(alarms.quiet).containsExactly(key, Instant.parse("2026-12-30T00:00:00Z").toEpochMilli())

        board.kinds.clear()
        widgets.draw()
        runCurrent()
        assertThat(alarms.quiet).isEmpty()
        val drawn = board.days.size
        remind("Tea", 5)
        runCurrent()
        assertThat(board.days).hasSize(drawn)
    }

    @Test
    fun `details hide only with the lock and its switch, and at once`() = runTest {
        board.kinds += WidgetKind.DAY
        remind("Cake", 5)
        memories.saveMemory(testMemory("g", "Run a marathon", MemoryType.GOAL))
        watch()
        widgets.draw()
        for (lock in listOf(false, true)) {
            for (hide in listOf(false, true)) {
                for (goals in listOf(false, true)) {
                    settings.update { it.copy(appLock = lock, lockNotifications = hide, widgetGoals = goals) }
                    runCurrent()
                    val shown = board.days.last()
                    if (lock && hide) {
                        assertThat(shown).isInstanceOf(WidgetDay.Numbers::class.java)
                    } else {
                        assertThat(lines().any { it is DayLine.Goal }).isEqualTo(goals)
                    }
                    // For a lock screen, whatever the settings say.
                    assertThat(board.numbers.last()).isInstanceOf(WidgetDay.Numbers::class.java)
                }
            }
        }
    }

    @Test
    fun `what changes during a drawing is in the next one`() = runTest {
        board.kinds += WidgetKind.DAY
        remind("Cake", 5)
        watch()
        board.meanwhile = { settings.settings.value = AppSettings(appLock = true) }
        widgets.draw()
        runCurrent()
        assertThat(board.days.last()).isInstanceOf(WidgetDay.Numbers::class.java)
    }

    @Test
    fun `the next day begins right when the clocks change`() = runTest {
        board.kinds += WidgetKind.DAY
        profile.update { it.copy(timeZoneId = "America/New_York") }
        val zone = ZoneId.of("America/New_York")
        // 23 and 25 hours long.
        for (day in listOf("2027-03-14", "2026-11-01")) {
            now = LocalDate.parse(day).atTime(0, 30).atZone(zone).toInstant()
            widgets.draw()
            assertThat(Instant.ofEpochMilli(alarms.quiet.getValue(key)).atZone(zone).toLocalDateTime())
                .isEqualTo(LocalDate.parse(day).plusDays(1).atStartOfDay())
        }
        widgets.cancelAll()
        assertThat(alarms.quiet).isEmpty()
    }
}
