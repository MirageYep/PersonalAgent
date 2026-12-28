package io.github.mirageyep.personalagent.feature.launch

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import androidx.core.content.IntentCompat
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.domain.provider.ImportReader
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.domain.schedule.CheckIns

/** What another app, a shortcut, the tile or a link asked for. Nothing here is carried out without the user. */
sealed interface LaunchRequest {
    /** An import link, shown on the import confirmation screen. */
    data class ImportProviders(val link: String) : LaunchRequest {
        /** The link can contain an API key. */
        override fun toString() = "ImportProviders(…)"
    }

    /** Today, ready to type. */
    data object NewThread : LaunchRequest

    /** Home as it is: a part of a widget without a page of its own was tapped. */
    data object OpenHome : LaunchRequest

    /** Today with the model switcher open. */
    data object SwitchModel : LaunchRequest

    /** Shared text and images, put into the composer on Today. Never sent automatically. */
    data class Share(val text: String, val images: List<String>) : LaunchRequest

    /** A notification about this chat was tapped: Home, then the chat over it, at [messageId] if there is one. */
    data class OpenChat(val conversationId: String, val messageId: String? = null) : LaunchRequest

    /** A notification without a chat was tapped: Home with the Tasks page open. */
    data object OpenTasks : LaunchRequest

    /** The daily check-in was tapped: Today with this question quoted in the composer. Nothing is sent. */
    data class CheckIn(val question: Int) : LaunchRequest

    /** The Quick Settings tile was pressed long: Home, then Settings over it. */
    data object OpenSettings : LaunchRequest

    companion object {
        /** base64 of 64 KB plus the prefix; anything longer cannot be a valid link. */
        private const val MAX_LINK_CHARS = 96 * 1024
        const val MAX_SHARED_CHARS = 100_000
        private const val MAX_SHARED_IMAGES = 10

        fun of(intent: Intent?): LaunchRequest? {
            if (intent == null) return null
            // Reopening the app from the recents list delivers the old intent again.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            return when (intent.action) {
                Intent.ACTION_VIEW ->
                    intent.data?.takeIf { it.scheme.equals(TransferCodec.SCHEME, ignoreCase = true) }
                        // Over-long links are passed through; the import screen reports them as too large.
                        ?.let { ImportProviders(it.toString().take(MAX_LINK_CHARS)) }

                AppIntents.ACTION_NEW_THREAD -> NewThread

                AppIntents.ACTION_OPEN_HOME -> OpenHome

                AppIntents.ACTION_SWITCH_MODEL -> SwitchModel

                TileService.ACTION_QS_TILE_PREFERENCES -> OpenSettings

                AppIntents.ACTION_OPEN_CHAT ->
                    intent.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID)?.takeIf { it.isNotBlank() }
                        ?.let { chat ->
                            val message = intent.getStringExtra(AppIntents.EXTRA_MESSAGE_ID)
                            OpenChat(chat, message?.takeIf { it.isNotBlank() })
                        }
                        ?: OpenTasks

                AppIntents.ACTION_OPEN_TASKS -> OpenTasks

                AppIntents.ACTION_CHECK_IN ->
                    intent.getIntExtra(AppIntents.EXTRA_QUESTION, -1).takeIf { it in 0 until CheckIns.QUESTIONS }
                        ?.let(::CheckIn) ?: NewThread

                Intent.ACTION_SEND ->
                    share(
                        intent,
                        listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                    )

                Intent.ACTION_SEND_MULTIPLE ->
                    share(
                        intent,
                        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    )

                else -> null
            }
        }

        private fun share(intent: Intent, streams: List<Uri>): LaunchRequest? {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            // In the composer it would go to a model, with the key it may contain.
            if (ImportReader.isLink(text)) return ImportProviders(text.take(MAX_LINK_CHARS))
            // Browsers put the page title into the subject and only the link into the text.
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            val full = if (subject.isEmpty() || subject in text) text else "$subject\n$text".trim()
            // Only content providers: a file path could name one of this app's own files.
            val images =
                streams.filter { it.scheme == ContentResolver.SCHEME_CONTENT }
                    .takeIf { intent.type?.startsWith("image/") == true }.orEmpty()
                    .take(MAX_SHARED_IMAGES).map { it.toString() }
            if (full.isEmpty() && images.isEmpty()) return null
            return Share(full.take(MAX_SHARED_CHARS), images)
        }
    }
}
