package io.github.mirageyep.personalagent.data.alarm

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AndroidAlarmSchedulerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val scheduler = AndroidAlarmScheduler(context)

    @After
    fun reset() = ShadowAlarmManager.reset()

    @Test
    fun `alarms are exact wake-ups when allowed, inexact otherwise, one per key`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.schedule(AlarmKey("reminder", "r1"), 5_000)
        scheduler.schedule(AlarmKey("reminder", "r1"), 6_000)
        val exact = shadowOf(manager).scheduledAlarms.single()
        assertThat(exact.type).isEqualTo(AlarmManager.RTC_WAKEUP)
        assertThat(exact.triggerAtMs).isEqualTo(6_000)
        assertThat(exact.windowLengthMs).isEqualTo(ShadowAlarmManager.WINDOW_EXACT)
        assertThat(exact.allowWhileIdle).isTrue()
        val intent = shadowOf(exact.operation).savedIntent
        assertThat(intent.action).isEqualTo(AlarmReceiver.ACTION_ALARM)
        assertThat(intent.getStringExtra(AlarmReceiver.EXTRA_KIND) to intent.getStringExtra(AlarmReceiver.EXTRA_ID))
            .isEqualTo("reminder" to "r1")

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertThat(scheduler.exactAllowed()).isFalse()
        scheduler.schedule(AlarmKey("reminder", "r2"), 9_000)
        val inexact = shadowOf(manager).scheduledAlarms.single { it.triggerAtMs == 9_000L }
        assertThat(inexact.windowLengthMs).isNotEqualTo(ShadowAlarmManager.WINDOW_EXACT)
        assertThat(inexact.allowWhileIdle).isTrue()
        assertThat(shadowOf(manager).scheduledAlarms).hasSize(2)
    }

    @Test
    fun `a quiet alarm does not wake the phone`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.scheduleQuietly(AlarmKey("widget", "day"), 5_000)
        val quiet = shadowOf(manager).scheduledAlarms.single()
        assertThat(quiet.type).isEqualTo(AlarmManager.RTC)
        assertThat(quiet.windowLengthMs).isEqualTo(600_000)
        assertThat(quiet.allowWhileIdle).isFalse()
        scheduler.cancel(AlarmKey("widget", "day"))
        assertThat(shadowOf(manager).scheduledAlarms).isEmpty()
    }

    @Test
    fun `cancelling removes only that alarm`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.schedule(AlarmKey("reminder", "a"), 5_000)
        scheduler.schedule(AlarmKey("reminder", "b"), 7_000)
        scheduler.cancel(AlarmKey("reminder", "a"))
        scheduler.cancel(AlarmKey("reminder", "never-set"))
        val left = shadowOf(manager).scheduledAlarms.single()
        assertThat(shadowOf(left.operation).savedIntent.getStringExtra(AlarmReceiver.EXTRA_ID)).isEqualTo("b")
        assertThat(Intent.ACTION_TIME_CHANGED).isIn(RescheduleReceiver.ACTIONS)
    }
}
