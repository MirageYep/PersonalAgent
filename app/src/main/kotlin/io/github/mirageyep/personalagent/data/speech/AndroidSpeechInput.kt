package io.github.mirageyep.personalagent.data.speech

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechError
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.domain.speech.SpeechInput
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Android's speech recognition (PLAN §9.6.4). Every call to it has to come from the main thread. */
@Singleton
class AndroidSpeechInput
@Inject
constructor(@param:ApplicationContext private val context: Context) : SpeechInput {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var onFinish: (() -> Unit)? = null

    override fun phoneLanguages(): List<String> =
        LocaleList.getDefault().let { list -> List(list.size()) { list[it].toLanguageTag() } }

    override suspend fun recognizers(): List<Recognizer> = withContext(Dispatchers.Main) {
        val service = chosenService()
        val app = service?.let { Recognizer.SpeechApp(it.packageName, labelOf(it)) }
        val onPhone = Recognizer.OnPhone.takeIf { phoneListens() }
        // The test service of debug builds. A release has none.
        if (service?.packageName == context.packageName) listOfNotNull(app) else listOfNotNull(onPhone, app)
    }

    /** The one chosen in Android's settings, else any. */
    private fun chosenService(): ComponentName? {
        val services =
            context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) }
        val chosen =
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
                ?.let(ComponentName::unflattenFromString)
        return services.firstOrNull { it == chosen } ?: services.firstOrNull { it.packageName != context.packageName }
    }

    /** Android also says yes when the user has disabled the app that does it, and then every try fails. */
    private fun phoneListens(): Boolean =
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context) && phoneApp()?.let(::isEnabled) != false

    /** The app behind the phone's own recognition, as Android's configuration names it. */
    internal var phoneApp: () -> String? = {
        @SuppressLint("DiscouragedApi")
        val id =
            Resources.getSystem()
                .getIdentifier("config_defaultOnDeviceSpeechRecognitionService", "string", "android")
        if (id == 0) null else ComponentName.unflattenFromString(Resources.getSystem().getString(id))?.packageName
    }

    /** One that Cupcake cannot see counts as enabled. */
    private fun isEnabled(app: String): Boolean = try {
        context.packageManager.getApplicationInfo(app, PackageManager.MATCH_DISABLED_COMPONENTS).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        true
    }

    private fun labelOf(service: ComponentName): String = context.packageManager.run {
        if (service.packageName == context.packageName) {
            getServiceInfo(service, 0).loadLabel(this)
        } else {
            getApplicationInfo(service.packageName, 0).loadLabel(this)
        }.toString()
    }

    /** Null when the speech app is gone. */
    private fun create(recognizer: Recognizer): SpeechRecognizer? = when (recognizer) {
        Recognizer.OnPhone ->
            if (phoneListens()) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                null
            }

        is Recognizer.SpeechApp ->
            chosenService()?.takeIf { it.packageName == recognizer.packageName }
                ?.let { SpeechRecognizer.createSpeechRecognizer(context, it) }
    }

    private fun request(recognizer: Recognizer, language: String?) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            language?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false)
            }
            // It means "only offline", so a speech app would fail where it needs its servers.
            if (recognizer is Recognizer.OnPhone) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

    override suspend fun languages(recognizer: Recognizer): List<SpeechLanguage>? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else askLanguages(recognizer)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun askLanguages(recognizer: Recognizer): List<SpeechLanguage>? = withContext(Dispatchers.Main) {
        val android = create(recognizer) ?: return@withContext null
        val answer = CompletableDeferred<RecognitionSupport?>()
        try {
            android.checkRecognitionSupport(
                request(recognizer, null),
                context.mainExecutor,
                object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        answer.complete(support)
                    }

                    override fun onError(error: Int) {
                        answer.complete(null)
                    }
                }
            )
            withTimeoutOrNull(ANSWER_MS) { answer.await() }?.run {
                installedOnDeviceLanguages.map { SpeechLanguage(it, SpeechLanguage.State.READY) } +
                    pendingOnDeviceLanguages.map { SpeechLanguage(it, SpeechLanguage.State.LOADING) } +
                    supportedOnDeviceLanguages.map { SpeechLanguage(it, SpeechLanguage.State.LOADABLE) } +
                    onlineLanguages.map { SpeechLanguage(it, SpeechLanguage.State.ONLINE) }
            }?.ifEmpty { null }
        } finally {
            android.destroy()
        }
    }

    override suspend fun load(recognizer: Recognizer, language: String): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            false
        } else {
            withContext(Dispatchers.Main) {
                val android = create(recognizer) ?: return@withContext false
                try {
                    val request = request(recognizer, language)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        begins(android, request)
                    } else {
                        android.triggerModelDownload(request)
                        // It takes the request to the service first.
                        delay(ANSWER_MS)
                        true
                    }
                } finally {
                    android.destroy()
                }
            }
        }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun begins(android: SpeechRecognizer, request: Intent): Boolean {
        val answer = CompletableDeferred<Boolean>()
        var silent = false
        android.triggerModelDownload(
            request,
            context.mainExecutor,
            object : ModelDownloadListener {
                override fun onProgress(completedPercent: Int) {
                    answer.complete(true)
                }

                override fun onSuccess() {
                    answer.complete(true)
                }

                override fun onScheduled() {
                    answer.complete(true)
                }

                override fun onError(error: Int) {
                    silent = error == SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS
                    answer.complete(silent)
                }
            }
        )
        // Android may be asking the user.
        val begins = withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: true
        if (silent) {
            // A service that cannot tell how far it is has not begun: it wants to be asked without a listener.
            android.triggerModelDownload(request)
            delay(ANSWER_MS)
        }
        return begins
    }

    override fun finish() {
        onFinish?.invoke()
    }

    override fun listen(recognizer: Recognizer, language: String): Flow<SpeechEvent> = callbackFlow {
        val android = create(recognizer)
        if (android == null) {
            trySend(SpeechEvent.Failed(SpeechError.STOPPED))
            close()
            return@callbackFlow
        }

        fun end(event: SpeechEvent) {
            trySend(event)
            close()
        }
        // Music pauses. Losing the focus means nothing: the speech app may ask for it itself.
        val focus =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                ).build()

        fun watch(ms: Long): Job = launch {
            delay(ms)
            end(SpeechEvent.Failed(SpeechError.STOPPED))
        }
        val start = watch(ANSWER_MS)
        var finished = false
        val stop = {
            if (!finished) {
                finished = true
                start.cancel()
                android.stopListening()
                watch(ANSWER_MS)
            }
        }
        onFinish = stop
        val listener =
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    start.cancel()
                    trySend(SpeechEvent.Ready)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    trySend(SpeechEvent.Level(((rmsdB - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0f, 1f)))
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    start.cancel()
                    textOf(partialResults)?.let { trySend(SpeechEvent.Partial(it)) }
                }

                override fun onResults(results: Bundle?) {
                    end(textOf(results)?.let(SpeechEvent::Heard) ?: SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
                }

                override fun onError(error: Int) = end(SpeechEvent.Failed(errorOf(error)))

                override fun onBeginningOfSpeech() = Unit

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            }
        audio.requestAudioFocus(focus)
        android.setRecognitionListener(listener)
        android.startListening(request(recognizer, language))
        launch {
            delay(LONGEST_MS)
            stop()
        }
        awaitClose {
            if (onFinish === stop) onFinish = null
            android.cancel()
            android.destroy()
            audio.abandonAudioFocusRequest(focus)
        }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.Main)

    private fun textOf(results: Bundle?): String? =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    internal companion object {
        /** Without an answer for so long, nobody is there. */
        const val ANSWER_MS = 5_000L
        const val LONGEST_MS = 120_000L

        /** What recognizers send for silence and for a loud voice. */
        const val QUIET_DB = -2f
        const val LOUD_DB = 10f

        fun errorOf(android: Int): SpeechError = when (android) {
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_NO_MATCH -> SpeechError.NOTHING_HEARD

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechError.NO_PERMISSION

            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                SpeechError.NO_LANGUAGE

            SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_SERVER ->
                SpeechError.UNREACHABLE

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> SpeechError.BUSY

            else -> SpeechError.STOPPED
        }
    }
}
