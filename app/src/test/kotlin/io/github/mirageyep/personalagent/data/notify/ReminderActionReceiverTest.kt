package io.github.mirageyep.personalagent.data.notify

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.testing.testReminder
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class ReminderActionReceiverTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject lateinit var reminders: ReminderRepository

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() = hilt.inject()

    private fun tap(minutes: Int) {
        context.sendBroadcast(
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ReminderActionReceiver.ACTION_SNOOZE)
                .putExtra(ReminderActionReceiver.EXTRA_ID, "r1")
                .putExtra(ReminderActionReceiver.EXTRA_MINUTES, minutes)
        )
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun status() = runBlocking { reminders.get("r1")!!.status }

    @Test
    fun `a button of the notification puts the reminder off`() {
        val shown = testReminder().copy(sourceConversationId = null, status = ReminderStatus.FIRED)
        runBlocking { reminders.save(shown) }
        tap(minutes = 7) // no such button
        val before = System.currentTimeMillis()
        tap(minutes = 60)
        val end = System.currentTimeMillis() + 5_000
        while (status() == ReminderStatus.FIRED && System.currentTimeMillis() < end) Thread.sleep(20)
        assertThat(status()).isEqualTo(ReminderStatus.PENDING)
        assertThat(runBlocking { reminders.get("r1")!!.dueAt }).isAtLeast(before + 3_600_000)
    }
}
