package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.Spoken
import kotlinx.coroutines.flow.MutableStateFlow

/** Reads until the test ends it. */
class FakeSpeaker(var possible: Boolean = false) : Speaker {
    override val state = MutableStateFlow<SpeakerState>(SpeakerState.Quiet)
    var pieces = emptyList<Spoken>()
    var closed = false

    override suspend fun possible() = possible

    override fun read(id: String, pieces: List<Spoken>) {
        this.pieces = pieces
        state.value = SpeakerState.Reading(id)
    }

    override fun stop() {
        state.value = SpeakerState.Quiet
    }

    override fun close() {
        stop()
        closed = true
    }
}
