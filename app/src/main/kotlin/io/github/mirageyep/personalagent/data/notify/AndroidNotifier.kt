package io.github.mirageyep.personalagent.data.notify

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.core.ui.clockTime
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.notify.ApprovalKind
import io.github.mirageyep.personalagent.domain.notify.ApprovalSummary
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.notify.TaskNotice
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Android notifications (PLAN §9.3.8). Lock screens see only a public version that names no content. */
@Singleton
class AndroidNotifier
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val visibility: AppVisibility,
    private val settings: SettingsRepository,
    @param:ApplicationScope private val scope: CoroutineScope
) : Notifier {
    private val manager = NotificationManagerCompat.from(context)

    private data class Waiting(
        val conversationId: String,
        val callId: String,
        val title: String?,
        val preview: ToolPreview
    )

    /** Per chat, the call that waits; posted when Cupcake goes to the background. */
    private val waiting = ConcurrentHashMap<String, Waiting>()

    init {
        scope.launch {
            visibility.visible.collect { visible -> if (!visible) waiting.values.forEach { postApproval(it) } }
        }
    }

    /**
     * The app lock is on and hides what notifications say, also on an unlocked phone. Waits for the settings, because an
     * alarm can have started this process a moment ago.
     */
    private suspend fun hidesDetails(): Boolean = settings.settings.first().let { it.appLock && it.lockNotifications }

    override fun createChannels() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_REMINDERS, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_reminders))
                .setDescription(context.getString(R.string.channel_reminders_desc))
                .build()
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_TASKS, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_tasks))
                .setDescription(context.getString(R.string.channel_tasks_desc))
                .build()
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_CHECK_INS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.channel_checkins))
                .setDescription(context.getString(R.string.channel_checkins_desc))
                .build()
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_APPROVALS, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_approvals))
                .setDescription(context.getString(R.string.channel_approvals_desc))
                .build()
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_REPLIES, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.channel_replies))
                .setDescription(context.getString(R.string.channel_replies_desc))
                .setShowBadge(false)
                .build()
        )
    }

    override fun canNotify(): Boolean = allowed(CHANNEL_REMINDERS)

    /** Also when the user has not turned this channel off. */
    private fun allowed(channel: String): Boolean = allowed() &&
        manager.getNotificationChannelCompat(channel)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

    private fun allowed(): Boolean = manager.areNotificationsEnabled() &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override suspend fun showReminder(reminder: Reminder, threadTitle: String?, late: Boolean) {
        if (!canNotify()) return
        val hidden = hidesDetails()
        val setIn =
            when {
                threadTitle != null -> context.getString(R.string.notify_reminder_set_in, threadTitle)

                reminder.sourceConversationId != null -> context.getString(R.string.notify_reminder_set_in_chat)

                // Made by hand, or its chat is gone.
                else -> null
            }
        val wasDue = if (late) {
            context.getString(
                R.string.notify_reminder_late,
                clockTime(context, reminder.dueAt)
            )
        } else {
            null
        }
        val text =
            listOfNotNull(
                wasDue,
                (
                    if (late) {
                        setIn?.replaceFirstChar {
                            it.lowercaseChar()
                        }
                    } else {
                        setIn
                    }
                    ).takeIf { !hidden }
            )
                .joinToString(" · ").ifEmpty { null }
        val public =
            NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(context.getString(R.string.notify_reminder_public))
                .build()
        val tag = REMINDER_TAG + reminder.id
        val notification =
            builder(CHANNEL_REMINDERS, tag)
                .setContentTitle(if (hidden) context.getString(R.string.notify_reminder_public) else reminder.text)
                .setContentText(text)
                .setWhen(reminder.dueAt)
                .setShowWhen(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setContentIntent(openIntent(reminder.sourceConversationId, tag))
                .apply { RemindersManager.SNOOZE_MINUTES.forEach { addAction(snooze(reminder.id, it)) } }
                .build()
        post(tag, notification)
    }

    private fun snooze(id: String, minutes: Int): NotificationCompat.Action {
        val label = if (minutes < 60) R.string.reminder_snooze_10 else R.string.reminder_snooze_60
        val intent =
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(ReminderActionReceiver.ACTION_SNOOZE)
                .setIdentifier("snooze/$id/$minutes")
                .putExtra(ReminderActionReceiver.EXTRA_ID, id)
                .putExtra(ReminderActionReceiver.EXTRA_MINUTES, minutes)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pending = PendingIntent.getBroadcast(context, 0, intent, flags)
        return NotificationCompat.Action.Builder(0, context.getString(label), pending).build()
    }

    override fun cancelReminder(id: String) = manager.cancel(REMINDER_TAG + id, 0)

    override suspend fun showTask(notice: TaskNotice) {
        val onScreen = visibility.visible.value
        if (onScreen && notice.byHand) return
        val hidden = hidesDetails()
        val title =
            when {
                hidden -> context.getString(R.string.notify_task_public)
                notice.failed -> context.getString(R.string.notify_task_failed, notice.name)
                else -> notice.name
            }
        val text =
            when {
                notice.paused -> context.getString(R.string.notify_task_paused_text)
                notice.failed -> context.getString(R.string.notify_task_failed_text)
                hidden -> null
                else -> notice.text ?: context.getString(R.string.notify_task_done_text)
            }
        val public =
            NotificationCompat.Builder(context, CHANNEL_TASKS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(context.getString(R.string.notify_task_public))
                .build()
        val tag = TASK_TAG + notice.taskId
        val notification =
            builder(CHANNEL_TASKS, tag)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(text?.let { NotificationCompat.BigTextStyle().bigText(it) })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setSilent(onScreen || notice.silent)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setContentIntent(openIntent(notice.chatId, tag, notice.messageId))
                .build()
        post(tag, notification)
    }

    override fun showCheckIn(question: Int): Boolean {
        if (visibility.visible.value || !allowed(CHANNEL_CHECK_INS)) return false
        val public =
            NotificationCompat.Builder(context, CHANNEL_CHECK_INS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(context.getString(R.string.notify_checkin_public))
                .build()
        val notification =
            builder(CHANNEL_CHECK_INS, CHECK_IN_TAG)
                .setContentTitle(context.resources.getStringArray(R.array.check_in_questions)[question])
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setContentIntent(
                    open(AppIntents.ACTION_CHECK_IN, CHECK_IN_TAG) { putExtra(AppIntents.EXTRA_QUESTION, question) }
                )
                .build()
        post(CHECK_IN_TAG, notification)
        return true
    }

    override suspend fun approvalWaiting(
        conversationId: String,
        callId: String,
        threadTitle: String?,
        preview: ToolPreview
    ) {
        val w = Waiting(conversationId, callId, threadTitle, preview)
        waiting[conversationId] = w
        if (!visibility.visible.value) postApproval(w)
    }

    override fun approvalEnded(conversationId: String) {
        waiting.remove(conversationId)
        manager.cancel(APPROVAL_TAG + conversationId, 0)
    }

    override fun cancelApprovals() {
        waiting.clear()
        manager.activeNotifications.filter { it.tag?.startsWith(APPROVAL_TAG) == true }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    private suspend fun postApproval(w: Waiting) {
        if (!allowed(CHANNEL_APPROVALS)) return
        val hidden = hidesDetails()
        // Decided while the settings were read.
        if (waiting[w.conversationId] !== w) return
        val tag = APPROVAL_TAG + w.conversationId
        val public =
            NotificationCompat.Builder(context, CHANNEL_APPROVALS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(context.getString(R.string.notify_approval_public_title))
                .setContentText(context.getString(R.string.notify_approval_public_text))
                .build()
        val deny =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, ApprovalActionReceiver::class.java)
                    .setAction(ApprovalActionReceiver.ACTION_DENY)
                    .setIdentifier("deny/${w.conversationId}/${w.callId}")
                    .putExtra(AppIntents.EXTRA_CONVERSATION_ID, w.conversationId)
                    .putExtra(ApprovalActionReceiver.EXTRA_CALL_ID, w.callId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        val notification =
            builder(CHANNEL_APPROVALS, tag)
                .setContentTitle(
                    context.getString(
                        if (hidden) {
                            R.string.notify_approval_public_title
                        } else {
                            approvalTitle(ApprovalSummary.kind(w.preview))
                        }
                    )
                )
                .setContentText(
                    if (hidden) {
                        context.getString(
                            R.string.notify_approval_public_text
                        )
                    } else {
                        ApprovalSummary.line(w.preview)
                    }
                )
                .setSubText(w.title.takeIf { !hidden })
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setContentIntent(openIntent(w.conversationId, tag))
                // Only Deny: the card in the chat shows exactly what would run; this line cannot (PLAN §9.3.8).
                // And nobody can decide about what they cannot see.
                .apply { if (!hidden) addAction(0, context.getString(R.string.tool_deny), deny) }
                .build()
        post(tag, notification)
    }

    private fun approvalTitle(kind: ApprovalKind): Int = when (kind) {
        ApprovalKind.RUN -> R.string.tool_approve_run
        ApprovalKind.EDIT_FILE -> R.string.tool_approve_edit
        ApprovalKind.CREATE_FILE -> R.string.tool_approve_create
        ApprovalKind.OPEN_PAGE -> R.string.tool_approve_web
        ApprovalKind.NEW_NOTE -> R.string.tool_approve_note_new
        ApprovalKind.CHANGE_NOTE -> R.string.tool_approve_note_change
        ApprovalKind.REMINDER -> R.string.tool_approve_reminder
        ApprovalKind.MEMORY -> R.string.tool_approve_memory
        ApprovalKind.OTHER -> R.string.tool_approve_read
    }

    /**
     * What the foreground service for [chats] shows (DEC-023): nothing about their content, so lock screens show it
     * too. Android usually holds it back for 10 seconds, so a reply that ends sooner shows nothing.
     */
    fun replying(chats: Set<String>): Notification =
        working(R.string.notify_replying_title, R.string.notify_replying_text, chats.firstOrNull())

    /** The same while a scheduled task runs; it opens the Tasks page. */
    fun runningTask(): Notification =
        working(R.string.notify_task_working_title, R.string.notify_task_working_text, conversationId = null)

    private fun working(title: Int, text: Int, conversationId: String?) = NotificationCompat
        .Builder(context, CHANNEL_REPLIES)
        .setSmallIcon(R.drawable.ic_stat_cupcake)
        .setContentTitle(context.getString(title))
        .setContentText(context.getString(text))
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOngoing(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
        .setContentIntent(openIntent(conversationId, REPLYING_TAG))
        .build()

    override fun cancelAll() = manager.cancelAll()

    /**
     * What [post] shows under [tag], in a group of its own. Android 16 collects notifications without a group and lets
     * only the first of them make a sound, so a reminder would come in silence while an older one is still there.
     */
    private fun builder(channel: String, tag: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat_cupcake)
        .setGroup(tag)

    private fun post(tag: String, notification: Notification) {
        if (!allowed()) return
        try {
            manager.notify(tag, 0, notification)
        } catch (e: SecurityException) {
            // The permission was revoked a moment ago.
        }
    }

    /** Opens the chat, or the Tasks page when there is none (any more). */
    private fun openIntent(conversationId: String?, tag: String, messageId: String? = null): PendingIntent =
        if (conversationId == null) {
            open(AppIntents.ACTION_OPEN_TASKS, tag)
        } else {
            open(AppIntents.ACTION_OPEN_CHAT, tag) {
                putExtra(AppIntents.EXTRA_CONVERSATION_ID, conversationId)
                messageId?.let { putExtra(AppIntents.EXTRA_MESSAGE_ID, it) }
            }
        }

    private fun open(action: String, tag: String, extras: Intent.() -> Unit = {}): PendingIntent {
        val launcher = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val intent =
            Intent()
                .setComponent(launcher?.component)
                .setPackage(context.packageName)
                .setAction(action)
                .setIdentifier("open/$tag")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply(extras)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    companion object {
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_TASKS = "tasks"
        const val CHANNEL_CHECK_INS = "checkins"
        const val CHANNEL_APPROVALS = "approvals"
        const val CHANNEL_REPLIES = "replies"
        const val REMINDER_TAG = "reminder:"
        const val TASK_TAG = "task:"
        const val CHECK_IN_TAG = "checkin"
        const val APPROVAL_TAG = "approval:"
        private const val REPLYING_TAG = "replying"
    }
}
