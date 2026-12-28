package io.github.mirageyep.personalagent.core.common

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Actions and extras of the intents that notifications, widgets, the Quick Settings tile and shortcuts open Cupcake with. */
object AppIntents {
    const val ACTION_OPEN_CHAT = "io.github.mirageyep.personalagent.action.OPEN_CHAT"
    const val ACTION_OPEN_TASKS = "io.github.mirageyep.personalagent.action.OPEN_TASKS"
    const val EXTRA_CONVERSATION_ID = "conversation_id"
    const val EXTRA_MESSAGE_ID = "message_id"

    /** With the number of the question, never its text: other apps can send this too. */
    const val ACTION_CHECK_IN = "io.github.mirageyep.personalagent.action.CHECK_IN"
    const val EXTRA_QUESTION = "question"

    /** Home, as it is. */
    const val ACTION_OPEN_HOME = "io.github.mirageyep.personalagent.action.OPEN_HOME"

    /** Both `shortcuts.xml` use the same text. */
    const val ACTION_NEW_THREAD = "io.github.mirageyep.personalagent.action.NEW_THREAD"
    const val ACTION_SWITCH_MODEL = "io.github.mirageyep.personalagent.action.SWITCH_MODEL"

    /** What a tap opens. The [tag] tells taps apart: two with the same one share their extras. */
    fun open(context: Context, action: String, tag: String, extras: Intent.() -> Unit = {}): PendingIntent {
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
}
