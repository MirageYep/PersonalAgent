package io.github.mirageyep.personalagent.feature.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.ui.MicrophoneAnswer
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.speech.Dictation
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.speech.SpeechError
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.domain.speech.SpeechInput
import io.github.mirageyep.personalagent.domain.speech.SpokenText
import io.github.mirageyep.personalagent.domain.speech.VoiceChoice
import io.github.mirageyep.personalagent.domain.speech.VoiceLanguages
import io.github.mirageyep.personalagent.domain.speech.VoiceSetup
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VoicePhase { IDLE, STARTING, LISTENING }

/** Why nothing is heard. */
sealed interface VoiceProblem {
    data object NothingHeard : VoiceProblem

    /** [blocked]: Android does not ask any more. */
    data class Permission(val blocked: Boolean) : VoiceProblem

    /** [loader] can load it, [other] could listen instead. */
    data class Language(
        val tag: String,
        val loader: Recognizer? = null,
        val loading: Boolean = false,
        val other: VoiceChoice.Listen? = null
    ) : VoiceProblem

    data object Unreachable : VoiceProblem

    data object Busy : VoiceProblem

    data object Stopped : VoiceProblem
}

data class VoiceState(
    /** Turned on in the settings. */
    val on: Boolean = false,
    /** What the phone has; null until that is known. */
    val recognizers: List<Recognizer>? = null,
    /** Who would listen now. */
    val listener: Recognizer? = null,
    /** The language chosen in the settings; null: like the phone. */
    val chosen: String? = null,
    val languages: VoiceLanguages = VoiceLanguages(),
    val phase: VoicePhase = VoicePhase.IDLE,
    /** What it listens in. */
    val language: String? = null,
    val partial: String = "",
    /** For the field. Stays until the field has taken it. */
    val heard: String? = null,
    val problem: VoiceProblem? = null,
    /** The sheet names this one and asks. */
    val consent: Recognizer? = null,
    val asksPermission: Boolean = false
) {
    val active get() = phase != VoicePhase.IDLE

    /** The microphone is in the composer. */
    val button get() = on && recognizers?.isEmpty() != true

    /** The plus menu leads to it. */
    val offered get() = !on && recognizers.orEmpty().isNotEmpty()
}

/** Speaking instead of typing, and reading aloud (PLAN §9.6.4): one for Home, one for each chat and one for the settings. */
@HiltViewModel
class VoiceViewModel
@Inject
constructor(
    private val input: SpeechInput,
    private val setup: VoiceSetup,
    private val settings: SettingsRepository,
    private val speaker: Speaker
) : ViewModel() {
    private val _state = MutableStateFlow(VoiceState())
    val state = _state.asStateFlow()

    /** Apart from the state, because it changes many times a second. */
    private val _level = MutableStateFlow(0f)
    val level = _level.asStateFlow()

    private val canRead = MutableStateFlow(false)
    val reading =
        combine(canRead, speaker.state, ::ReadingUi).stateIn(viewModelScope, SharingStarted.Eagerly, ReadingUi())

    private var job: Job? = null

    /** What waits for the user's consent or for Android's permission. Null: only the settings change. */
    private var waiting: VoiceChoice.Listen? = null
    private var thenListen = false

    /** The list of languages is open. What ends meanwhile waits in [ended], because another language drops it. */
    private var choosing = false
    private var ended: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            settings.settings.collect { s -> _state.update { it.copy(on = s.voiceInput, chosen = s.voiceLanguage) } }
        }
        refresh()
    }

    /** An app may have come or gone while Cupcake was away. */
    fun refresh() {
        viewModelScope.launch {
            val recognizers = setup.recognizers()
            _state.update { it.copy(recognizers = recognizers) }
            canRead.value = speaker.possible()
        }
    }

    /** For the settings: who listens, and in which languages. */
    fun look() {
        viewModelScope.launch {
            val recognizers = setup.recognizers()
            _state.update { it.copy(recognizers = recognizers, listener = it.listener ?: recognizers.firstOrNull()) }
            val listener = listenerOf(setup.choice()) ?: recognizers.firstOrNull()
            val languages = setup.languages(ask = true)
            _state.update { it.copy(listener = listener, languages = languages) }
        }
    }

    private fun listenerOf(choice: VoiceChoice): Recognizer? = when (choice) {
        is VoiceChoice.Listen -> choice.recognizer
        is VoiceChoice.Load -> choice.recognizer
        is VoiceChoice.NoLanguage, VoiceChoice.Nobody -> null
    }

    /** The button: begins, or finishes what is being said. */
    fun speak() {
        when (_state.value.phase) {
            VoicePhase.IDLE -> begin(null)
            VoicePhase.STARTING -> cancel()
            VoicePhase.LISTENING -> input.finish()
        }
    }

    /** The app that can do it where the phone cannot. */
    fun useOther() {
        begin((_state.value.problem as? VoiceProblem.Language)?.other ?: return)
    }

    /** From the settings: only asks, and does not listen. */
    fun turnOn() {
        thenListen = false
        viewModelScope.launch {
            val who = listenerOf(setup.choice()) ?: setup.recognizers().firstOrNull() ?: return@launch
            _state.update { it.copy(consent = who) }
        }
    }

    fun turnOff() {
        stop()
        viewModelScope.launch { settings.update { it.copy(voiceInput = false, voiceService = null) } }
    }

    private fun begin(choice: VoiceChoice?) {
        job?.cancel()
        forget()
        speaker.stop()
        thenListen = true
        _level.value = 0f
        _state.update { it.copy(phase = VoicePhase.STARTING, language = null, partial = "", problem = null) }
        job =
            viewModelScope.launch {
                val found = choice ?: setup.choice()
                val who = listenerOf(found) ?: setup.recognizers().firstOrNull()
                when {
                    who == null -> _state.update { it.copy(phase = VoicePhase.IDLE, recognizers = emptyList()) }

                    !VoiceSetup.allows(settings.settings.first(), who) -> {
                        waiting = found as? VoiceChoice.Listen
                        _state.update { it.copy(phase = VoicePhase.IDLE, consent = who) }
                    }

                    found is VoiceChoice.Listen -> {
                        waiting = found
                        _state.update { it.copy(language = found.language, asksPermission = true) }
                    }

                    else -> end(missing(found))
                }
            }
    }

    private fun missing(choice: VoiceChoice): VoiceProblem = when (choice) {
        is VoiceChoice.Load ->
            VoiceProblem.Language(choice.language, choice.recognizer, choice.loading, choice.other)

        is VoiceChoice.NoLanguage -> VoiceProblem.Language(choice.language)

        is VoiceChoice.Listen -> VoiceProblem.Language(choice.language, other = choice)

        VoiceChoice.Nobody -> VoiceProblem.Stopped
    }

    fun onConsent(yes: Boolean) {
        val who = _state.value.consent ?: return
        _state.update { it.copy(consent = null) }
        if (!yes) return
        viewModelScope.launch {
            settings.update {
                it.copy(
                    voiceInput = true,
                    voiceService = (who as? Recognizer.SpeechApp)?.packageName ?: it.voiceService
                )
            }
            if (thenListen) begin(waiting) else _state.update { it.copy(asksPermission = true) }
        }
    }

    fun onPermission(answer: MicrophoneAnswer) {
        if (!_state.value.asksPermission) return
        _state.update { it.copy(asksPermission = false) }
        if (!thenListen) return
        val listen = waiting ?: return
        if (answer == MicrophoneAnswer.ALLOWED) {
            listen(listen)
        } else {
            end(VoiceProblem.Permission(blocked = answer == MicrophoneAnswer.BLOCKED))
        }
    }

    /** The permission may have come from Android's settings. */
    fun onPermissionThere() {
        if (_state.value.problem is VoiceProblem.Permission) _state.update { it.copy(problem = null) }
    }

    private fun listen(listen: VoiceChoice.Listen) {
        job?.cancel()
        job =
            viewModelScope.launch {
                input.listen(listen.recognizer, listen.language).collect { event ->
                    when (event) {
                        SpeechEvent.Ready -> _state.update { it.copy(phase = VoicePhase.LISTENING) }

                        is SpeechEvent.Level -> _level.value = event.value

                        is SpeechEvent.Partial ->
                            _state.update { it.copy(phase = VoicePhase.LISTENING, partial = event.text) }

                        is SpeechEvent.Heard -> {
                            _state.update { it.copy(partial = event.text) }
                            unlessChoosing { end(null) }
                        }

                        is SpeechEvent.Failed ->
                            unlessChoosing { job = viewModelScope.launch { fail(listen, event.error) } }
                    }
                }
            }
    }

    private fun unlessChoosing(end: () -> Unit) {
        if (choosing) ended = end else end()
    }

    private fun forget() {
        choosing = false
        ended = null
    }

    private suspend fun fail(listen: VoiceChoice.Listen, error: SpeechError) {
        val problem =
            when (error) {
                // Something was heard before the silence.
                SpeechError.NOTHING_HEARD ->
                    if (_state.value.partial.isBlank()) VoiceProblem.NothingHeard else null

                SpeechError.NO_PERMISSION -> VoiceProblem.Permission(blocked = false)

                SpeechError.NO_LANGUAGE -> {
                    setup.refuse(listen)
                    missing(setup.choice()).let { p ->
                        if (p is VoiceProblem.Language) p.copy(tag = listen.language) else p
                    }
                }

                SpeechError.UNREACHABLE -> VoiceProblem.Unreachable

                SpeechError.BUSY -> VoiceProblem.Busy

                SpeechError.STOPPED -> VoiceProblem.Stopped
            }
        end(problem)
    }

    /** What was heard so far goes into the field. */
    private fun end(problem: VoiceProblem?) = _state.update {
        val text = it.partial.trim()
        val before = it.heard.orEmpty()
        it.copy(
            phase = VoicePhase.IDLE,
            partial = "",
            heard = if (text.isEmpty()) it.heard else before + Dictation.join(before, text, ""),
            problem = problem
        )
    }

    /** The cross: what was said is dropped. */
    fun cancel() {
        job?.cancel()
        forget()
        _state.update { it.copy(phase = VoicePhase.IDLE, partial = "", asksPermission = false) }
    }

    /** Cupcake or the page goes away. The question for the permission stays. */
    fun stop() {
        speaker.stop()
        if (!_state.value.active || _state.value.asksPermission) return
        job?.cancel()
        forget()
        end(null)
    }

    /** [codeWord] stands for a block of code. */
    fun read(id: String, markdown: String, codeWord: String) {
        if (_state.value.active) stop()
        speaker.read(id, SpokenText.pieces(markdown, codeWord))
    }

    fun stopReading() = speaker.stop()

    /** The answer may have been deleted, or another version is shown. */
    fun onShown(ids: Set<String>) {
        val id = reading.value.id ?: return
        if (id !in ids) speaker.stop()
    }

    /** Gets what was heard and not put into the field when the page is gone for good: the page itself stops before that. */
    var onLeft: (String) -> Unit = {}

    override fun onCleared() {
        stop()
        _state.value.heard?.let { onLeft(it) }
        speaker.close()
    }

    fun onHeardTaken() = _state.update { it.copy(heard = null) }

    fun closeProblem() = _state.update { it.copy(problem = null) }

    fun load() {
        val problem = _state.value.problem as? VoiceProblem.Language ?: return
        val loader = problem.loader ?: return
        _state.update { it.copy(problem = problem.copy(loading = true)) }
        viewModelScope.launch {
            if (!setup.load(loader, problem.tag)) {
                _state.update { if (it.problem == null) it else it.copy(problem = VoiceProblem.Stopped) }
            }
        }
    }

    /** What is known already: a recognizer that listens is not asked. */
    fun showLanguages() {
        choosing = true
        viewModelScope.launch {
            val languages = setup.languages(ask = false)
            _state.update { it.copy(languages = languages) }
        }
    }

    /** The list is closed. After another language nothing is left to end. */
    fun hideLanguages() {
        val end = ended
        forget()
        end?.invoke()
    }

    /** While it listens, it begins anew: what was heard in the wrong language is worth nothing. */
    fun setLanguage(tag: String?) {
        val again = _state.value.active
        if (again) cancel()
        viewModelScope.launch {
            settings.update { it.copy(voiceLanguage = tag) }
            if (again) begin(null)
        }
    }
}
