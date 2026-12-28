package io.github.mirageyep.personalagent

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi

/**
 * Hears what nobody said, for tests on an emulator without sound: English and Chinese a sentence, German silence, French
 * no network. Spanish has to be loaded first, Italian never answers. Only in debug builds.
 */
class FakeRecognitionService : RecognitionService() {
    private val handler = Handler(Looper.getMainLooper())
    private var last = ""

    private fun texts(text: String) =
        Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    override fun onStartListening(intent: Intent, listener: Callback) {
        val language = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE).orEmpty().take(2)
        last = ""
        if (language == "it") return
        if (language == "es" && !spanish) return listener.error(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        listener.readyForSpeech(Bundle())
        when (language) {
            "de" -> handler.postDelayed({ listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }, 3_000)

            "fr" -> {
                say(listener, listOf("bonjour"))
                handler.postDelayed({ listener.error(SpeechRecognizer.ERROR_NETWORK) }, 2_500)
            }

            "zh" -> hear(listener, listOf("明天", "明天上午", "明天上午十点开会"))

            "es" -> hear(listener, listOf("hola", "hola a todos"))

            else -> hear(listener, listOf("remind", "remind me to", "remind me to water the plants"))
        }
    }

    private fun say(listener: Callback, steps: List<String>) = steps.forEachIndexed { i, text ->
        handler.postDelayed(
            {
                last = text
                listener.rmsChanged(4f + i)
                listener.partialResults(texts(text))
            },
            STEP_MS * (i + 1)
        )
    }

    private fun hear(listener: Callback, steps: List<String>) {
        say(listener, steps)
        handler.postDelayed({ listener.results(texts(steps.last())) }, STEP_MS * (steps.size + 2))
    }

    override fun onStopListening(listener: Callback) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ listener.results(texts(last)) }, 300)
    }

    override fun onCancel(listener: Callback) = handler.removeCallbacksAndMessages(null)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCheckRecognitionSupport(recognizerIntent: Intent, supportCallback: SupportCallback) {
        val support = RecognitionSupport.Builder()
        listOf("en-US", "zh-CN", "de-DE", "fr-FR", "it-IT").forEach(support::addInstalledOnDeviceLanguage)
        if (spanish) support.addInstalledOnDeviceLanguage("es-ES") else support.addSupportedOnDeviceLanguage("es-ES")
        supportCallback.onSupportResult(support.build())
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onTriggerModelDownload(recognizerIntent: Intent) {
        spanish = true
    }

    private companion object {
        const val STEP_MS = 900L
        var spanish = false
    }
}
