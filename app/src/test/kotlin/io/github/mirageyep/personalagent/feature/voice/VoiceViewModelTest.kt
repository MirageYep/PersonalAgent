package io.github.mirageyep.personalagent.feature.voice

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.ui.MicrophoneAnswer
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.SpeechError
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage.State
import io.github.mirageyep.personalagent.domain.speech.VoiceChoice
import io.github.mirageyep.personalagent.domain.speech.VoiceSetup
import io.github.mirageyep.personalagent.testing.FakeSpeaker
import io.github.mirageyep.personalagent.testing.FakeSpeechInput
import io.github.mirageyep.personalagent.testing.MemSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val app = Recognizer.SpeechApp("com.speech", "Speech app")
    private val input = FakeSpeechInput(listOf(Recognizer.OnPhone))
    private val speaker = FakeSpeaker(possible = true)
    private val settings = MemSettings(AppSettings(voiceInput = true))
    private val vm by lazy { VoiceViewModel(input, VoiceSetup(input, settings), settings, speaker) }
    private val state get() = vm.state.value

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: TestScope.() -> Unit) = runTest(dispatcher) {
        vm
        runCurrent()
        block()
    }

    private fun TestScope.speak() {
        vm.speak()
        runCurrent()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
    }

    private fun TestScope.say(vararg events: SpeechEvent) {
        input.say(*events)
        runCurrent()
    }

    @Test
    fun `an utterance goes into the field and is not lost before that`() = test {
        assertThat(state.button).isTrue()
        speak()
        assertThat(state.phase).isEqualTo(VoicePhase.STARTING)
        say(SpeechEvent.Ready, SpeechEvent.Level(0.7f), SpeechEvent.Partial("hello"))
        assertThat(state.phase).isEqualTo(VoicePhase.LISTENING)
        assertThat(state.partial).isEqualTo("hello")
        assertThat(state.language).isEqualTo("en-US")
        assertThat(vm.level.value).isEqualTo(0.7f)
        vm.speak()
        assertThat(input.finished).isEqualTo(1)
        say(SpeechEvent.Heard("hello there"))
        assertThat(state.run { Triple(phase, heard, problem) }).isEqualTo(Triple(VoicePhase.IDLE, "hello there", null))
        assertThat(input.listening).isFalse()

        // The field was not on the screen yet.
        speak()
        say(SpeechEvent.Heard("and more"))
        assertThat(state.heard).isEqualTo("hello there and more")
        vm.onHeardTaken()
        assertThat(state.heard).isNull()
    }

    @Test
    fun `what was heard is handed on when the page is gone for good`() = test {
        val store = ViewModelStore().apply { put("voice", vm) }
        val left = mutableListOf<String>()
        vm.onLeft = { left += it }
        speak()
        say(SpeechEvent.Partial("water the"))
        vm.stop()
        runCurrent()
        assertThat(input.listening).isFalse()
        assertThat(left).isEmpty()
        store.clear()
        assertThat(left).containsExactly("water the")
    }

    @Test
    fun `off, it asks first, and a no changes nothing`() = test {
        settings.settings.value = AppSettings()
        runCurrent()
        assertThat(state.run { button to offered }).isEqualTo(false to true)
        vm.speak()
        runCurrent()
        assertThat(state.consent).isEqualTo(Recognizer.OnPhone)
        assertThat(state.active).isFalse()
        vm.onConsent(false)
        runCurrent()
        assertThat(state.run { consent to asksPermission }).isEqualTo(null to false)
        assertThat(settings.settings.value).isEqualTo(AppSettings())

        vm.speak()
        runCurrent()
        vm.onConsent(true)
        runCurrent()
        assertThat(settings.settings.value.run { voiceInput to voiceService }).isEqualTo(true to null)
        assertThat(state.asksPermission).isTrue()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(input.asked).containsExactly(Recognizer.OnPhone to "en-US")
    }

    @Test
    fun `another speech app needs another yes`() = test {
        input.recognizers = listOf(app)
        speak()
        assertThat(input.asked).isEmpty()
        assertThat(state.consent).isEqualTo(app)
        vm.onConsent(true)
        runCurrent()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(settings.settings.value.voiceService).isEqualTo("com.speech")
        assertThat(input.asked).hasSize(1)
        say(SpeechEvent.Heard("one"))

        val other = Recognizer.SpeechApp("com.other", "Other")
        input.recognizers = listOf(other)
        speak()
        assertThat(state.consent).isEqualTo(other)
        assertThat(input.asked).hasSize(1)
    }

    @Test
    fun `the switch in the settings asks for the microphone and does not listen`() = test {
        settings.settings.value = AppSettings()
        vm.turnOn()
        runCurrent()
        vm.onConsent(true)
        runCurrent()
        assertThat(state.asksPermission).isTrue()
        vm.onPermission(MicrophoneAnswer.DENIED)
        runCurrent()
        assertThat(state.run { Triple(on, problem, active) }).isEqualTo(Triple(true, null, false))
        assertThat(input.asked).isEmpty()
        vm.turnOff()
        runCurrent()
        assertThat(state.on).isFalse()
    }

    @Test
    fun `without the microphone a line says so, until it is allowed`() = test {
        vm.speak()
        runCurrent()
        vm.onPermission(MicrophoneAnswer.DENIED)
        assertThat(state.problem).isEqualTo(VoiceProblem.Permission(blocked = false))
        vm.speak()
        runCurrent()
        assertThat(state.asksPermission).isTrue()
        vm.onPermission(MicrophoneAnswer.BLOCKED)
        assertThat(state.problem).isEqualTo(VoiceProblem.Permission(blocked = true))
        assertThat(state.active).isFalse()
        vm.onPermissionThere()
        assertThat(state.problem).isNull()
        assertThat(input.asked).isEmpty()
    }

    @Test
    fun `the cross drops it, and leaving keeps it`() = test {
        speak()
        say(SpeechEvent.Ready, SpeechEvent.Partial("wrong"))
        vm.cancel()
        runCurrent()
        assertThat(state.run { Triple(heard, partial, active) }).isEqualTo(Triple(null, "", false))
        assertThat(input.listening).isFalse()

        speak()
        say(SpeechEvent.Ready, SpeechEvent.Partial("so far"))
        vm.stop()
        runCurrent()
        assertThat(state.run { heard to active }).isEqualTo("so far" to false)
        assertThat(input.listening).isFalse()
    }

    @Test
    fun `a tap before it is ready gives up, and leaving does not close the question for the microphone`() = test {
        speak()
        vm.speak()
        runCurrent()
        assertThat(state.active).isFalse()
        assertThat(input.listening).isFalse()

        vm.speak()
        runCurrent()
        vm.stop()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(input.listening).isTrue()
    }

    @Test
    fun `errors keep the text and give a reason`() = test {
        val reasons =
            mapOf(
                SpeechError.UNREACHABLE to VoiceProblem.Unreachable,
                SpeechError.BUSY to VoiceProblem.Busy,
                SpeechError.STOPPED to VoiceProblem.Stopped,
                SpeechError.NO_PERMISSION to VoiceProblem.Permission(blocked = false),
                // Something was heard.
                SpeechError.NOTHING_HEARD to null
            )
        reasons.forEach { (error, problem) ->
            speak()
            say(SpeechEvent.Ready, SpeechEvent.Partial("text"), SpeechEvent.Failed(error))
            assertThat(state.run { heard to problem }).isEqualTo("text" to problem)
            assertThat(state.problem).isEqualTo(problem)
            vm.onHeardTaken()
        }
        speak()
        say(SpeechEvent.Ready, SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        assertThat(state.run { heard to problem }).isEqualTo(null to VoiceProblem.NothingHeard)
        vm.closeProblem()
        assertThat(state.problem).isNull()
    }

    @Test
    fun `another language begins anew and is remembered`() = test {
        input.languages[Recognizer.OnPhone] =
            listOf(SpeechLanguage("en-US", State.READY), SpeechLanguage("cmn-Hans-CN", State.READY))
        speak()
        say(SpeechEvent.Ready, SpeechEvent.Partial("knee how"))
        vm.setLanguage("cmn-Hans-CN")
        runCurrent()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(input.asked.last()).isEqualTo(Recognizer.OnPhone to "cmn-Hans-CN")
        assertThat(state.run { heard to partial }).isEqualTo(null to "")
        assertThat(settings.settings.value.voiceLanguage).isEqualTo("cmn-Hans-CN")
    }

    @Test
    fun `what ends while the languages are open waits for them`() = test {
        speak()
        say(SpeechEvent.Ready, SpeechEvent.Partial("knee how"))
        vm.showLanguages()
        say(SpeechEvent.Heard("knee how"))
        assertThat(state.run { heard to active }).isEqualTo(null to true)
        // The same language again, or none: nothing is lost.
        vm.hideLanguages()
        runCurrent()
        assertThat(state.run { heard to active }).isEqualTo("knee how" to false)
        vm.onHeardTaken()

        speak()
        say(SpeechEvent.Ready)
        vm.showLanguages()
        say(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        vm.setLanguage("de-DE")
        runCurrent()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(state.run { heard to problem }).isEqualTo(null to null)
        assertThat(input.asked.last().second).isEqualTo("de-DE")

        // Leaving with the list open keeps the text too.
        say(SpeechEvent.Ready)
        vm.showLanguages()
        say(SpeechEvent.Heard("hallo"))
        vm.stop()
        assertThat(state.run { heard to active }).isEqualTo("hallo" to false)
        vm.hideLanguages()
        assertThat(state.heard).isEqualTo("hallo")
    }

    @Test
    fun `a language to load, or the app instead`() = test {
        input.recognizers = listOf(Recognizer.OnPhone, app)
        input.languages[Recognizer.OnPhone] = listOf(SpeechLanguage("en-US", State.LOADABLE))
        speak()
        val problem = state.problem as VoiceProblem.Language
        assertThat(problem.run { Triple(tag, loader, loading) })
            .isEqualTo(Triple("en-US", Recognizer.OnPhone, false))
        assertThat(problem.other).isEqualTo(VoiceChoice.Listen(app, "en-US"))
        vm.load()
        runCurrent()
        assertThat(input.loaded).containsExactly("en-US")
        assertThat((state.problem as VoiceProblem.Language).loading).isTrue()

        vm.useOther()
        runCurrent()
        assertThat(state.consent).isEqualTo(app)
        vm.onConsent(true)
        runCurrent()
        vm.onPermission(MicrophoneAnswer.ALLOWED)
        runCurrent()
        assertThat(input.asked).containsExactly(app to "en-US")
        vm.cancel()

        // It has been loaded by now.
        input.languages[Recognizer.OnPhone] = listOf(SpeechLanguage("en-US", State.READY))
        speak()
        assertThat(input.asked.last()).isEqualTo(Recognizer.OnPhone to "en-US")
        vm.cancel()
    }

    @Test
    fun `a recognizer that turns out not to know the language is not asked again`() = test {
        input.recognizers = listOf(Recognizer.OnPhone, app)
        speak()
        say(SpeechEvent.Failed(SpeechError.NO_LANGUAGE))
        val problem = state.problem as VoiceProblem.Language
        assertThat(problem.run { loader to other }).isEqualTo(null to VoiceChoice.Listen(app, "en-US"))
        speak()
        assertThat(state.consent).isEqualTo(app)
        assertThat(input.asked).hasSize(1)

        input.recognizers = listOf(Recognizer.OnPhone)
        speak()
        assertThat(state.problem).isEqualTo(VoiceProblem.Language("en-US"))
    }

    @Test
    fun `a phone that cannot`() = test {
        input.recognizers = emptyList()
        vm.refresh()
        runCurrent()
        assertThat(state.run { button to offered }).isEqualTo(false to false)
        speak()
        assertThat(state.active).isFalse()
        input.recognizers = listOf(app)
        vm.refresh()
        runCurrent()
        assertThat(state.button).isTrue()
    }

    @Test
    fun `the settings list the languages of the phone first`() = test {
        input.phone = listOf("zh-Hans-CN", "en-GB")
        vm.look()
        runCurrent()
        // It does not say.
        assertThat(state.languages.phone.map { it.tag }).containsExactly("zh-Hans-CN", "en-GB").inOrder()
        assertThat(state.languages.others.map { it.tag }).containsExactly("en-US")

        val telling = FakeSpeechInput(listOf(Recognizer.OnPhone, app)).apply { phone = input.phone }
        telling.languages[Recognizer.OnPhone] = listOf(SpeechLanguage("en-US", State.LOADABLE))
        telling.languages[app] =
            listOf("fr-FR", "cmn-Hans-CN", "en-US").map { SpeechLanguage(it, State.ONLINE) }
        val other = VoiceViewModel(telling, VoiceSetup(telling, settings), settings, FakeSpeaker())
        other.look()
        runCurrent()
        assertThat(other.state.value.languages.phone).containsExactly(
            SpeechLanguage("cmn-Hans-CN", State.ONLINE),
            SpeechLanguage("en-US", State.LOADABLE)
        ).inOrder()
        assertThat(other.state.value.languages.others.map { it.tag }).containsExactly("fr-FR")
        assertThat(other.state.value.listener).isEqualTo(Recognizer.OnPhone)
    }

    @Test
    fun `reading and listening end each other, and leaving ends both`() = test {
        assertThat(vm.reading.value.possible).isTrue()
        vm.read("a", "One. Two.\n```\nx\n```", "Code.")
        runCurrent()
        assertThat(vm.reading.value.id).isEqualTo("a")
        assertThat(speaker.pieces.map { it.text }).containsExactly("One.", "Two.", "Code.").inOrder()
        speak()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
        say(SpeechEvent.Ready, SpeechEvent.Partial("so far"))
        vm.read("b", "Three.", "Code.")
        runCurrent()
        assertThat(input.listening).isFalse()
        assertThat(state.heard).isEqualTo("so far")
        assertThat(vm.reading.value.id).isEqualTo("b")
        vm.stop()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
    }

    @Test
    fun `an answer that is not shown any more is not read`() = test {
        vm.read("a", "One.", "Code.")
        runCurrent()
        vm.onShown(setOf("q", "a"))
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("a"))
        vm.onShown(setOf("q", "a2"))
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
    }
}
