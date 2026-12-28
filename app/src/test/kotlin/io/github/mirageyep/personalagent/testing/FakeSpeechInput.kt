package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.domain.speech.SpeechInput
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Hears what the test says. */
class FakeSpeechInput(var recognizers: List<Recognizer> = emptyList()) : SpeechInput {
    var phone = listOf("en-US")
    val languages = HashMap<Recognizer, List<SpeechLanguage>>()

    /** Who was asked to listen, and in which language. */
    val asked = mutableListOf<Pair<Recognizer, String>>()
    val loaded = mutableListOf<String>()
    var loads = true
    var finished = 0

    /** Whether the microphone is open. */
    var listening = false
        private set
    private var events = Channel<SpeechEvent>(Channel.UNLIMITED)

    override fun phoneLanguages() = phone

    override suspend fun recognizers() = recognizers

    override suspend fun languages(recognizer: Recognizer) = languages[recognizer]

    override fun listen(recognizer: Recognizer, language: String): Flow<SpeechEvent> = flow {
        asked += recognizer to language
        events = Channel(Channel.UNLIMITED)
        listening = true
        try {
            for (event in events) {
                emit(event)
                if (event is SpeechEvent.Heard || event is SpeechEvent.Failed) return@flow
            }
        } finally {
            listening = false
        }
    }

    fun say(vararg said: SpeechEvent) = said.forEach { events.trySend(it) }

    override fun finish() {
        finished++
    }

    override suspend fun load(recognizer: Recognizer, language: String): Boolean {
        loaded += language
        return loads
    }
}
