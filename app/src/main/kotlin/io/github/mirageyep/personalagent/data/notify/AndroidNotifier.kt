package io.github.mirageyep.personalagent.data.notify

import android.Manifest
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
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.notify.Notifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import javax.inject.Singleton

/** Android notifications (PLAN §9.3.8). Lock screens see only a public version that names no content. */
@Singleton
class AndroidNotifier
@Inject
constructor(@param:ApplicationContext private val context: Context) : Notifier {
    private val manager = NotificationManagerCompat.from(context)

    override fun createChannels() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_REMINDERS, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_reminders))
                .setDescription(context.getString(R.string.channel_reminders_desc))
                .build()
        )
    }

    override fun canNotify(): Boolean = allowed() &&
        manager.getNotificationChannelCompat(CHANNEL_REMINDERS)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

    private fun allowed(): Boolean = manager.areNotificationsEnabled() &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override fun showReminder(reminder: Reminder, threadTitle: String?, late: Boolean) {
        if (!canNotify()) return
        val setIn =
            threadTitle?.let { context.getString(R.string.notify_reminder_set_in, it) }
                ?: context.getString(R.string.notify_reminder_set_in_chat)
        val text =
            if (late) {
                context.getString(R.string.notify_reminder_late, time(reminder.dueAt)) + " · " +
                    setIn.replaceFirstChar { it.lowercaseChar() }
            } else {
                setIn
            }
        val public =
            NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(context.getString(R.string.notify_reminder_public))
                .build()
        val tag = REMINDER_TAG + reminder.id
        val notification =
            NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_cupcake)
                .setContentTitle(reminder.text)
                .setContentText(text)
                .setWhen(reminder.dueAt)
                .setShowWhen(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .setContentIntent(openIntent(reminder.sourceConversationId, tag))
                .build()
        post(tag, notification)
    }

    override fun cancelReminder(id: String) = manager.cancel(REMINDER_TAG + id, 0)

    override fun cancelAll() = manager.cancelAll()

    private fun post(tag: String, notification: android.app.Notification) {
        if (!allowed()) return
        try {
            manager.notify(tag, 0, notification)
        } catch (e: SecurityException) {
            // The permission was revoked a moment ago.
        }
    }

    /** Opens the chat, or the Tasks page when there is none (any more). */
    private fun openIntent(conversationId: String?, tag: String): PendingIntent {
        val launcher = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val intent =
            Intent()
                .setComponent(launcher?.component)
                .setPackage(context.packageName)
                .setAction(if (conversationId != null) AppIntents.ACTION_OPEN_CHAT else AppIntents.ACTION_OPEN_TASKS)
                .setIdentifier("open/$tag")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        conversationId?.let { intent.putExtra(AppIntents.EXTRA_CONVERSATION_ID, it) }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun time(atMillis: Long): String = DateTimeFormatter.ofLocalizedTime(
        FormatStyle.SHORT
    ).format(Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()))

    companion object {
        const val CHANNEL_REMINDERS = "reminders"
        const val REMINDER_TAG = "reminder:"
    }
}
