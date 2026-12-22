package io.github.mirageyep.personalagent.data.notify

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AndroidNotifierTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val visibility = AppVisibility()
    private val notifier = AndroidNotifier(context, visibility, CoroutineScope(Dispatchers.Unconfined))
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

    private val command = ToolPreview.Command("rm -rf build\necho done", "~/cupcake", 60, emptySet())

    @Test
    fun `an approval is announced only while Cupcake is in the background, with Deny but never Allow`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        visibility.onActivityStarted(activity)
        notifier.approvalWaiting("c1", "call_1", "Cleanup", command)
        assertThat(shadowOf(system).getNotification("approval:c1", 0)).isNull()

        // Leaving the app shows what still waits.
        visibility.onActivityStopped(activity)
        val n = shadowOf(system).getNotification("approval:c1", 0)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Run this command?")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).isEqualTo("rm -rf build")
        assertThat(n.extras.getString(Notification.EXTRA_SUB_TEXT)).isEqualTo("Cleanup")
        assertThat(n.publicVersion.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is waiting for you")
        assertThat(n.actions.map { it.title.toString() }).containsExactly("Deny")
        val deny = shadowOf(n.actions.single().actionIntent).savedIntent
        assertThat(deny.action).isEqualTo(ApprovalActionReceiver.ACTION_DENY)
        assertThat(deny.getStringExtra(ApprovalActionReceiver.EXTRA_CALL_ID)).isEqualTo("call_1")
        assertThat(
            shadowOf(n.contentIntent).savedIntent.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID)
        ).isEqualTo("c1")

        notifier.approvalEnded("c1")
        assertThat(shadowOf(system).getNotification("approval:c1", 0)).isNull()
    }

    @Test
    fun `approvals in the background are shown at once and cleared at start`() {
        notifier.approvalWaiting(
            "c2",
            "call_9",
            null,
            ToolPreview.Web("https://example.com/?key=sk-test-1234567890abcdefghij", false, emptySet())
        )
        val n = shadowOf(system).getNotification("approval:c2", 0)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Open this web page?")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).doesNotContain("sk-test-1234567890")
        notifier.showReminder(reminder, null, late = false)
        notifier.cancelApprovals()
        assertThat(shadowOf(system).getNotification("approval:c2", 0)).isNull()
        assertThat(shadowOf(system).getNotification("reminder:r1", 0)).isNotNull()
    }

    @Test
    fun `a reply in the background shows quietly, without its content, and opens its chat`() {
        assertThat(system.getNotificationChannel(AndroidNotifier.CHANNEL_REPLIES).importance)
            .isEqualTo(NotificationManager.IMPORTANCE_LOW)
        val n = notifier.replying(setOf("c1"))
        assertThat(n.channelId).isEqualTo(AndroidNotifier.CHANNEL_REPLIES)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is still replying")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).isEqualTo("Tap to open the chat.")
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PUBLIC)
        val open = shadowOf(n.contentIntent).savedIntent
        assertThat(open.action).isEqualTo(AppIntents.ACTION_OPEN_CHAT)
        assertThat(open.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID)).isEqualTo("c1")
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
