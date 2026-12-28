package io.github.mirageyep.personalagent.feature.checkins

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import io.github.mirageyep.personalagent.domain.schedule.QuietHours
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testTask
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CheckInsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the page shows what is stored, and a change reaches the alarm`() = runTest(dispatcher) {
        // 2026-12-28 at 06:40 UTC.
        val w = ChatWorld(backgroundScope) { 1_798_440_000_000 }
        w.notifier.allowed = false
        val vm = CheckInsViewModel(w.taskRows, w.settings, w.checkIns, w.notifier)
        backgroundScope.launch { vm.state.collect {} }
        assertThat(vm.state.value).isEqualTo(CheckInsState(loading = false, notificationsOn = false))

        vm.setCheckIn(true)
        vm.setCheckInTime(LocalTime.of(19, 5))
        val alarm = w.alarms.alarms.getValue(AlarmKey(CheckIns.KIND, "daily"))
        assertThat(alarm - 1_798_440_000_000).isEqualTo((12 * 60 + 25) * 60_000L)
        val quiet = QuietHours(LocalTime.of(19, 0), LocalTime.MIDNIGHT)
        vm.setQuiet(quiet)
        w.taskRows.rows.value = listOf(testTask(), testTask(ScheduledTask.REFLECTION_ID))
        w.notifier.allowed = true
        vm.refreshNotifications()
        assertThat(vm.state.value).isEqualTo(
            CheckInsState(
                loading = false,
                checkIn = true,
                checkInAt = LocalTime.of(19, 5),
                quiet = quiet,
                reflection = testTask(ScheduledTask.REFLECTION_ID)
            )
        )
    }
}
