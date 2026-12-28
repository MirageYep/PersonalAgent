package io.github.mirageyep.personalagent.domain.speech

import kotlinx.coroutines.flow.Flow

/** Who writes down what the user says (PLAN §9.6.4). */
sealed interface Recognizer {
    /** The phone itself. The audio does not leave it. */
    data object OnPhone : Recognizer

    /** The app that is chosen in Android's settings. It may send the audio to its own servers. */
    data class SpeechApp(val packageName: String, val label: String) : Recognizer
}

data class SpeechLanguage(val tag: String, val state: State) {
    enum class State { READY, LOADING, LOADABLE, ONLINE }
}

enum class SpeechError { NOTHING_HEARD, NO_PERMISSION, NO_LANGUAGE, UNREACHABLE, BUSY, STOPPED }

sealed interface SpeechEvent {
    /** It listens now. */
    data object Ready : SpeechEvent

    /** How loud it is, from 0 to 1. */
    data class Level(val value: Float) : SpeechEvent

    data class Partial(val text: String) : SpeechEvent

    /** The last event. */
    data class Heard(val text: String) : SpeechEvent

    /** The last event. */
    data class Failed(val error: SpeechError) : SpeechEvent
}

interface SpeechInput {
    /** Those of the phone, in their order. */
    fun phoneLanguages(): List<String>

    /** The better one first. Empty: the phone has none. */
    suspend fun recognizers(): List<Recognizer>

    /** Null: it does not say. The same language can be there twice, for example to load and online. */
    suspend fun languages(recognizer: Recognizer): List<SpeechLanguage>?

    /** One utterance. Cancelling drops everything. */
    fun listen(recognizer: Recognizer, language: String): Flow<SpeechEvent>

    /** Ends listening; what was said still comes. */
    fun finish()

    /** Has it load a language. Android may ask the user. False: it does not even begin. */
    suspend fun load(recognizer: Recognizer, language: String): Boolean
}
