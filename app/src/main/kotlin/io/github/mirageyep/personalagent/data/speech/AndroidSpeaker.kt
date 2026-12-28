package io.github.mirageyep.personalagent.data.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.speech.PhoneVoice
import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.Spoken
import io.github.mirageyep.personalagent.domain.speech.Voices
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Android's text to speech (PLAN §9.6.4), one for each page. Only for the main thread. */
class AndroidSpeaker
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    @param:DefaultDispatcher private val default: CoroutineDispatcher
) : Speaker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val _state = MutableStateFlow<SpeakerState>(SpeakerState.Quiet)
    override val state = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var started = CompletableDeferred<Boolean>()
    private var job: Job? = null

    /** Tells the pieces of one reading from those of the last. */
    private var reading = 0

    override suspend fun possible(): Boolean = context.packageManager.queryIntentServices(
        Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),
        0
    ).isNotEmpty()

    override fun read(id: String, pieces: List<Spoken>) {
        stop()
        if (pieces.isEmpty()) return
        _state.value = SpeakerState.Reading(id)
        val number = ++reading
        job =
            scope.launch {
                val end = speak(number, pieces)
                // The voices may change before the next time.
                if (end != SpeakerState.Quiet) release()
                _state.value = end
            }
    }

    override fun stop() {
        job?.cancel()
        job = null
        tts?.stop()
        _state.value = SpeakerState.Quiet
    }

    override fun close() {
        stop()
        release()
    }

    private fun release() {
        tts?.shutdown()
        tts = null
    }

    private suspend fun start(): TextToSpeech? {
        // It may still be starting for a reading that was stopped.
        val engine =
            tts ?: CompletableDeferred<Boolean>().let { answer ->
                started = answer
                TextToSpeech(context) { answer.complete(it == TextToSpeech.SUCCESS) }.also { tts = it }
            }
        return engine.takeIf { withTimeoutOrNull(START_MS) { started.await() } == true }
    }

    private suspend fun speak(number: Int, pieces: List<Spoken>): SpeakerState {
        val engine = start() ?: return SpeakerState.Failed
        val queue =
            withContext(default) { choose(engine, pieces) }
        if (queue.isEmpty()) return SpeakerState.NoVoice(mainLanguage(pieces))
        val done = CompletableDeferred<Boolean>()
        val last = "$number:${queue.lastIndex}"
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == last) done.complete(true)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = failed(utteranceId)

                override fun onError(utteranceId: String?, errorCode: Int) = failed(utteranceId)

                private fun failed(utteranceId: String?) {
                    if (utteranceId?.startsWith("$number:") == true) done.complete(false)
                }
            }
        )
        engine.setAudioAttributes(Media)
        return withSound {
            queue.forEachIndexed { i, (piece, voice) ->
                engine.voice = voice
                engine.speak(piece.text, TextToSpeech.QUEUE_ADD, null, "$number:$i")
            }
            var ok: Boolean? = null
            // A voice app that has died says nothing more.
            while (ok == null) {
                ok = withTimeoutOrNull(START_MS) { done.await() } ?: if (engine.isSpeaking) null else false
            }
            if (ok) SpeakerState.Quiet else SpeakerState.Failed
        }
    }

    /** With the sound to itself. Stops when somebody else wants it, or when the headphones go. */
    private suspend fun withSound(block: suspend () -> SpeakerState): SpeakerState {
        val focus =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(Media)
                .setOnAudioFocusChangeListener { change ->
                    // The sound of a notification does not end it.
                    if (change < 0 && change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) stop()
                }.build()
        val unplugged =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = stop()
            }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return SpeakerState.Failed
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        try {
            return block()
        } finally {
            context.unregisterReceiver(unplugged)
            audio.abandonAudioFocusRequest(focus)
        }
    }

    /** Each piece with its voice. Empty if there is none for the main language; others are left out. */
    private fun choose(engine: TextToSpeech, pieces: List<Spoken>): List<Pair<Spoken, Voice>> {
        val voices = runCatching { engine.voices }.getOrNull().orEmpty().filterNotNull().associateBy { it.name }
        val phone =
            voices.values.map {
                PhoneVoice(
                    it.name,
                    it.locale.toLanguageTag(),
                    it.quality,
                    it.isNetworkConnectionRequired,
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                )
            }
        val preferred = runCatching { engine.defaultVoice }.getOrNull()?.name
        val region = Locale.getDefault().country
        val other = detect(pieces)
        val main = mainLanguage(pieces, other)
        val chosen =
            (pieces.mapNotNull { it.language } + other + main).distinct().associateWith { language ->
                Voices.pick(phone, language, preferred, region)?.let { voices[it.name] }
            }
        if (chosen[main] == null) return emptyList()
        return pieces.mapNotNull { piece -> chosen[piece.language ?: other]?.let { piece to it } }
    }

    private suspend fun mainLanguage(pieces: List<Spoken>): String =
        withContext(default) { mainLanguage(pieces, detect(pieces)) }

    /** The one with the most text. */
    private fun mainLanguage(pieces: List<Spoken>, other: String): String =
        pieces.groupBy { it.language ?: other }.maxBy { (_, all) -> all.sumOf { it.text.length } }.key

    /** The language of what the letters alone do not tell. Works on the phone. */
    private fun detect(pieces: List<Spoken>): String {
        val text = pieces.filter { it.language == null }.joinToString(" ") { it.text }.take(DETECT_CHARS)
        val phone = Locale.getDefault().toLanguageTag()
        if (text.isEmpty()) return phone
        val found =
            runCatching {
                val classifier = context.getSystemService(TextClassificationManager::class.java).textClassifier
                classifier.detectLanguage(TextLanguage.Request.Builder(text).build())
            }.getOrNull()
        return found?.takeIf { it.localeHypothesisCount > 0 }?.getLocale(0)?.toLanguageTag() ?: phone
    }

    internal companion object {
        const val START_MS = 5_000L
        private const val DETECT_CHARS = 1_000
        private val Media =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
    }
}
