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
import io.github.mirageyep.personalagent.domain.notify.TaskNotice
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.testing.MemSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
    private val settings = MemSettings()
    private val notifier = AndroidNotifier(context, visibility, settings, CoroutineScope(Dispatchers.Unconfined))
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
    fun `a reminder shows its text, opens its chat, and hides from the lock screen`() = runBlocking<Unit> {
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

    private fun textOf(tag: String) = shadowOf(system).getNotification(tag, 0).extras.getString(Notification.EXTRA_TEXT)

    @Test
    fun `a reminder without a chat opens the tasks page and names no chat`() = runBlocking<Unit> {
        val byHand = reminder.copy(sourceConversationId = null)
        notifier.showReminder(byHand, null, late = false)
        assertThat(textOf("reminder:r1")).isNull()
        notifier.showReminder(byHand, null, late = true)
        assertThat(textOf("reminder:r1")).matches("Was due at [^·]+")
        val open = shadowOf(shadowOf(system).getNotification("reminder:r1", 0).contentIntent).savedIntent
        assertThat(open.action).isEqualTo(AppIntents.ACTION_OPEN_TASKS)

        // Its chat has no title yet.
        notifier.showReminder(reminder, null, late = true)
        assertThat(textOf("reminder:r1")).endsWith(" · set in a chat")
    }

    @Test
    fun `a reminder can be put off from its notification`() = runBlocking<Unit> {
        notifier.showReminder(reminder, "Family", late = false)
        val actions = shadowOf(system).getNotification("reminder:r1", 0).actions
        assertThat(actions.map { it.title.toString() }).containsExactly("In 10 min", "In 1 hour").inOrder()
        val intents = actions.map { shadowOf(it.actionIntent).savedIntent }
        assertThat(intents.map { it.component?.className }.toSet())
            .containsExactly(ReminderActionReceiver::class.java.name)
        assertThat(intents.map { it.getStringExtra(ReminderActionReceiver.EXTRA_ID) }).containsExactly("r1", "r1")
        assertThat(intents.map { it.getIntExtra(ReminderActionReceiver.EXTRA_MINUTES, 0) })
            .containsExactly(10, 60).inOrder()
    }

    private val news = TaskNotice("t1", "Morning news", "c1", "A cake was baked.")

    private fun taskNotification() = shadowOf(system).getNotification("task:t1", 0)

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

    @Test
    fun `a finished task shows its first lines, opens its chat, and hides on lock screens`() = runBlocking<Unit> {
        assertThat(system.getNotificationChannel(AndroidNotifier.CHANNEL_TASKS).name.toString())
            .isEqualTo("Scheduled tasks")
        notifier.showTask(news)
        val n = taskNotification()
        assertThat(n.channelId).isEqualTo("tasks")
        assertThat(
            listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT).map {
                n.text(it)
            }
        )
            .containsExactly("Morning news", "A cake was baked.", "A cake was baked.").inOrder()
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(n.publicVersion.text(Notification.EXTRA_TITLE)).isEqualTo("A scheduled task has finished")
        assertThat(n.publicVersion.text(Notification.EXTRA_TEXT)).isNull()
        val open = shadowOf(n.contentIntent).savedIntent
        assertThat(open.action to open.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID))
            .isEqualTo(AppIntents.ACTION_OPEN_CHAT to "c1")

        // The next one replaces it. An incognito chat gives no text.
        notifier.showTask(news.copy(chatId = "c2", text = null))
        assertThat(shadowOf(system).size()).isEqualTo(1)
        assertThat(taskNotification().text(Notification.EXTRA_TEXT)).isEqualTo("Tap to read the answer.")
        // In the journal it opens at the run.
        notifier.showTask(news.copy(messageId = "m1"))
        assertThat(shadowOf(taskNotification().contentIntent).savedIntent.getStringExtra(AppIntents.EXTRA_MESSAGE_ID))
            .isEqualTo("m1")
    }

    @Test
    fun `a failed task says so, also when it is paused or never had a chat`() = runBlocking<Unit> {
        notifier.showTask(news.copy(text = null, failed = true))
        assertThat(taskNotification().run { text(Notification.EXTRA_TITLE) to text(Notification.EXTRA_TEXT) })
            .isEqualTo("“Morning news” could not run" to "Tap to see why.")
        notifier.showTask(news.copy(chatId = null, text = null, failed = true, paused = true))
        assertThat(taskNotification().text(Notification.EXTRA_TEXT))
            .isEqualTo("It failed three times in a row and is now paused.")
        assertThat(shadowOf(taskNotification().contentIntent).savedIntent.action)
            .isEqualTo(AppIntents.ACTION_OPEN_TASKS)
    }

    @Test
    fun `while Cupcake is on screen a task is silent, and one started by hand shows nothing`() = runBlocking<Unit> {
        notifier.showTask(news)
        val loud = taskNotification()
        visibility.onActivityStarted(Robolectric.buildActivity(Activity::class.java).setup().get())
        notifier.showTask(news.copy(text = "Not shown", byHand = true))
        assertThat(taskNotification()).isSameInstanceAs(loud)
        notifier.showTask(news.copy(text = "Silent"))
        assertThat(taskNotification().text(Notification.EXTRA_TEXT)).isEqualTo("Silent")
        assertThat(loud.makesNoSound() to taskNotification().makesNoSound()).isEqualTo(false to true)
    }

    @Test
    fun `in quiet hours a task is silent too`() = runBlocking<Unit> {
        notifier.showTask(news.copy(silent = true))
        assertThat(taskNotification().makesNoSound()).isTrue()
    }

    /** How a notification of a channel with sound says that it makes none. */
    private fun Notification.makesNoSound() = groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY

    /** Android 16 collects those without a group, and only the first of them makes a sound. */
    @Test
    fun `every notification has a group of its own, so that each can make a sound`() = runBlocking<Unit> {
        notifier.showReminder(reminder, null, late = false)
        notifier.showReminder(reminder.copy(id = "r2"), null, late = false)
        notifier.showTask(news)
        notifier.showCheckIn(0)
        notifier.approvalWaiting("c1", "call_1", null, command)
        val shown = shadowOf(system).allNotifications
        assertThat(shown.map { it.group })
            .containsExactly("reminder:r1", "reminder:r2", "task:t1", "checkin", "approval:c1")
        assertThat(shown.filter { it.makesNoSound() }).isEmpty()
    }

    private fun checkIn() = shadowOf(system).getNotification("checkin", 0)

    @Test
    fun `a check-in asks its question, opens Home with it, and names nothing on the lock screen`() {
        assertThat(notifier.showCheckIn(9)).isTrue()
        val n = checkIn()
        assertThat(n.channelId).isEqualTo("checkins")
        assertThat(n.text(Notification.EXTRA_TITLE)).isEqualTo("What is one small thing you could do for yourself?")
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(n.publicVersion.text(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is checking in")
        val open = shadowOf(n.contentIntent).savedIntent
        assertThat(LaunchRequest.of(open)).isEqualTo(LaunchRequest.CheckIn(9))
        assertThat(open.extras!!.keySet()).containsExactly(AppIntents.EXTRA_QUESTION)

        // The next one replaces it.
        assertThat(notifier.showCheckIn(0)).isTrue()
        assertThat(shadowOf(system).size()).isEqualTo(1)
        assertThat(LaunchRequest.of(shadowOf(checkIn().contentIntent).savedIntent)).isEqualTo(LaunchRequest.CheckIn(0))
    }

    @Test
    fun `no check-in while Cupcake is on screen, or when its channel or all notifications are off`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        visibility.onActivityStarted(activity)
        assertThat(notifier.showCheckIn(1)).isFalse()
        visibility.onActivityStopped(activity)
        val channel = system.getNotificationChannel(AndroidNotifier.CHANNEL_CHECK_INS)
        assertThat(channel.importance).isEqualTo(NotificationManager.IMPORTANCE_DEFAULT)
        channel.importance = NotificationManager.IMPORTANCE_NONE
        assertThat(notifier.showCheckIn(1)).isFalse()
        channel.importance = NotificationManager.IMPORTANCE_DEFAULT
        shadowOf(system).setNotificationsEnabled(false)
        assertThat(notifier.showCheckIn(1)).isFalse()
        assertThat(checkIn()).isNull()
    }

    private val command = ToolPreview.Command("rm -rf build\necho done", "~/cupcake", 60, emptySet())

    @Test
    fun `an approval is announced only in the background, with Deny but never Allow`() = runBlocking<Unit> {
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
    fun `approvals in the background are shown at once and cleared at start`() = runBlocking<Unit> {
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
    fun `a running task shows as quietly, without its name, and opens the tasks page`() {
        val n = notifier.runningTask()
        assertThat(n.channelId).isEqualTo(AndroidNotifier.CHANNEL_REPLIES)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is running a task")
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PUBLIC)
        assertThat(shadowOf(n.contentIntent).savedIntent.action).isEqualTo(AppIntents.ACTION_OPEN_TASKS)
    }

    @Test
    fun `nothing is posted while notifications are off`() = runBlocking<Unit> {
        shadowOf(system).setNotificationsEnabled(false)
        assertThat(notifier.canNotify()).isFalse()
        notifier.showReminder(reminder, null, late = false)
        assertThat(shadowOf(system).allNotifications).isEmpty()
        shadowOf(system).setNotificationsEnabled(true)
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canNotify()).isFalse()
    }

    @Test
    fun `with the app lock on nothing names what it is about`() = runBlocking<Unit> {
        settings.update { it.copy(appLock = true) }
        notifier.showReminder(reminder, "Family", late = false)
        notifier.showReminder(reminder.copy(id = "r2"), "Family", late = true)
        notifier.showTask(news)
        notifier.showTask(news.copy(taskId = "t2", text = null, failed = true))
        notifier.showTask(news.copy(taskId = "t3", text = null, failed = true, paused = true))
        notifier.approvalWaiting("c1", "call_1", "Cleanup", command)

        fun shown(tag: String) = shadowOf(system).getNotification(tag, 0)
            .run { text(Notification.EXTRA_TITLE) to text(Notification.EXTRA_TEXT) }
        assertThat(shown("reminder:r1")).isEqualTo("Reminder" to null)
        assertThat(shown("reminder:r2").first).isEqualTo("Reminder")
        assertThat(shown("reminder:r2").second).matches("Was due at [^·]+")
        assertThat(shown("task:t1")).isEqualTo("A scheduled task has finished" to null)
        assertThat(shown("task:t2")).isEqualTo("A scheduled task has finished" to "Tap to see why.")
        assertThat(shown("task:t3").second).isEqualTo("It failed three times in a row and is now paused.")
        assertThat(shown("approval:c1"))
            .isEqualTo("Cupcake is waiting for you" to "Open Cupcake to allow or deny.")
        val all = shadowOf(system).allNotifications
        assertThat(all.joinToString { it.extras.keySet().joinToString { key -> "${it.extras.get(key)}" } })
            .doesNotContainMatch("Mom|Family|Morning|cake was|Cleanup|build")
        // Putting a reminder off shows nothing, but nobody can deny what they cannot see.
        assertThat(shadowOf(system).getNotification("reminder:r1", 0).actions).hasLength(2)
        assertThat(shadowOf(system).getNotification("approval:c1", 0).actions).isNull()

        settings.update { it.copy(lockNotifications = false) }
        notifier.showTask(news)
        assertThat(shown("task:t1")).isEqualTo("Morning news" to "A cake was baked.")
        settings.update { it.copy(appLock = false, lockNotifications = true) }
        notifier.showReminder(reminder, "Family", late = false)
        assertThat(shown("reminder:r1").first).isEqualTo("Call Mom")
    }
}
