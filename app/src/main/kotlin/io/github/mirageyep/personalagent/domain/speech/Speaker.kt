package io.github.mirageyep.personalagent.domain.speech

import kotlinx.coroutines.flow.StateFlow

sealed interface SpeakerState {
    data object Quiet : SpeakerState

    /** [id] is that of the message. */
    data class Reading(val id: String) : SpeakerState

    /** None that works without the internet. */
    data class NoVoice(val language: String) : SpeakerState

    data object Failed : SpeakerState
}

/** Reads aloud in the phone's own voice. */
interface Speaker {
    val state: StateFlow<SpeakerState>

    /** Whether the phone has an app that speaks. */
    suspend fun possible(): Boolean

    /** Ends what was read before. */
    fun read(id: String, pieces: List<Spoken>)

    fun stop()

    /** Lets the voice app go. */
    fun close()
}

/** A voice of the phone. */
data class PhoneVoice(
    val name: String,
    val language: String,
    /** The higher the better. */
    val quality: Int,
    val needsInternet: Boolean,
    val loaded: Boolean
)

object Voices {
    /** [preferred] is the name of the one chosen in Android's settings, [region] that of the phone. */
    fun pick(voices: List<PhoneVoice>, language: String, preferred: String?, region: String): PhoneVoice? {
        // An online voice would send the answer to somebody whom the user never chose.
        val usable = voices.filter { !it.needsInternet && it.loaded }
        val fitting = usable.filter { SpeechLanguages.match(language, listOf(it.language)) != null }
        return fitting.firstOrNull { it.name == preferred }
            ?: fitting.filter { it.language.endsWith("-$region", ignoreCase = true) }.maxByOrNull { it.quality }
            ?: fitting.maxByOrNull { it.quality }
    }
}
