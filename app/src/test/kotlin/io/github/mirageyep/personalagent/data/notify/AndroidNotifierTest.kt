package io.github.mirageyep.personalagent.data.notify

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.domain.model.Reminder
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AndroidNotifierTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val notifier = AndroidNotifier(context)
    private val reminder =
        Reminder(
            "r1",
            "Call Mom",
            1_000_000,
            "Asia/Shanghai",
            sourceConversationId = "c1",
            createdAt = 1,
            updatedAt = 1
        )

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.createChannels()
    }

    @Test
    fun `the reminders channel is created in the app language`() {
        val channel = system.getNotificationChannel(AndroidNotifier.CHANNEL_REMINDERS)
        assertThat(channel.name.toString()).isEqualTo("Reminders")
        assertThat(channel.importance).isEqualTo(NotificationManager.IMPORTANCE_HIGH)
    }

    @Test
    fun `a reminder shows its text, opens its chat, and hides from the lock screen`() {
        notifier.showReminder(reminder, "Family", late = false)
        val n = shadowOf(system).getNotification("reminder:r1", 0)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Call Mom")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).isEqualTo("Set in “Family”")
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(n.publicVersion.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Reminder")
        assertThat(n.category).isEqualTo(Notification.CATEGORY_REMINDER)
        assertThat(n.`when`).isEqualTo(1_000_000)
        val open = shadowOf(n.contentIntent).savedIntent
        assertThat(open.action).isEqualTo(AppIntents.ACTION_OPEN_CHAT)
        assertThat(open.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID)).isEqualTo("c1")

        notifier.cancelReminder("r1")
        assertThat(shadowOf(system).getNotification("reminder:r1", 0)).isNull()
    }

    @Test
    fun `a late reminder without a chat says when it was due and opens the tasks page`() {
        notifier.showReminder(reminder.copy(sourceConversationId = null), null, late = true)
        val n = shadowOf(system).getNotification("reminder:r1", 0)
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).startsWith("Was due at ")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).endsWith(" · set in a chat")
        assertThat(shadowOf(n.contentIntent).savedIntent.action).isEqualTo(AppIntents.ACTION_OPEN_TASKS)
    }

    @Test
    fun `nothing is posted while notifications are off`() {
        shadowOf(system).setNotificationsEnabled(false)
        assertThat(notifier.canNotify()).isFalse()
        notifier.showReminder(reminder, null, late = false)
        assertThat(shadowOf(system).allNotifications).isEmpty()
        shadowOf(system).setNotificationsEnabled(true)
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canNotify()).isFalse()
    }
}
