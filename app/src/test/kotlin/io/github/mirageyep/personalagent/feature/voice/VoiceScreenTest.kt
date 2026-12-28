package io.github.mirageyep.personalagent.feature.voice

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.VoiceChoice
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class VoiceScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val phone = listOf(Recognizer.OnPhone)
    private var voice by mutableStateOf(VoiceState(on = true, recognizers = phone))
    private val draft = TextFieldState()
    private val log = mutableListOf<String>()
    private val question = ChatMessageUi("q", fromUser = true, text = "Water plants")

    private fun launch() = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ChatScreen(
                ChatUiState(loading = false, title = "T", modelName = "Sonnet", messages = listOf(question)),
                ChatActions(onSend = { log += "send $it" }, onEdit = { _, text -> log += "edit $text" }),
                draft = draft,
                voice =
                    VoiceUi(
                        voice,
                        onSpeak = { log += "speak" },
                        onCancel = { log += "cancel" },
                        onHeardTaken = { voice = voice.copy(heard = null) },
                        onLoad = { log += "load" },
                        onUseOther = { log += "other" },
                        onOpenSettings = { log += "settings" }
                    )
            )
        }
    }

    private val liveRegions = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)

    @Test
    fun `no microphone until it is on, only an entry in the plus menu`() {
        voice = VoiceState(recognizers = phone)
        launch()
        rule.onNodeWithContentDescription("Speak").assertDoesNotExist()
        rule.onNodeWithContentDescription("Add to message").performClick()
        rule.onNodeWithText("Speak").performClick()
        assertThat(log).containsExactly("speak")

        voice = voice.copy(on = true)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Speak").assertIsDisplayed()
        rule.onNodeWithContentDescription("Add to message").performClick()
        rule.onNodeWithText("Speak").assertDoesNotExist()
    }

    @Test
    fun `without a recognizer nothing offers it`() {
        voice = VoiceState(recognizers = emptyList())
        launch()
        rule.onNodeWithContentDescription("Add to message").performClick()
        rule.onNodeWithText("Speak").assertDoesNotExist()
    }

    @Test
    fun `while it listens Send and Enter wait, and nothing is announced`() {
        launch()
        // Nothing to send yet: the chips have the room.
        rule.onNodeWithContentDescription("Send").assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performTextInput("Hi")
        rule.onNodeWithContentDescription("Send").assertIsEnabled()
        voice = voice.copy(phase = VoicePhase.LISTENING, language = "en-US", partial = "remind me")
        rule.waitForIdle()
        rule.onNodeWithText("remind me").assertIsDisplayed()
        rule.onNodeWithText("English").assertIsDisplayed()
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
        assertThat(log).isEmpty()
        assertThat(rule.onAllNodes(liveRegions).fetchSemanticsNodes()).isEmpty()
        // One name for the button; only what its action does is new.
        val button = rule.onNodeWithContentDescription("Speak").fetchSemanticsNode()
        assertThat(button.config[SemanticsActions.OnClick].label).isEqualTo("finish speaking")
        rule.onNodeWithContentDescription("Speak").performClick()
        rule.onNodeWithContentDescription("Cancel").performClick()
        assertThat(log).containsExactly("speak", "cancel").inOrder()
    }

    @Test
    fun `the text lands at the cursor and is said once`() {
        draft.edit {
            append("Please today")
            selection = TextRange(6)
        }
        launch()
        voice = voice.copy(phase = VoicePhase.LISTENING, partial = "water")
        rule.waitForIdle()
        voice = voice.copy(phase = VoicePhase.IDLE, partial = "", heard = "water the plants")
        rule.waitForIdle()
        assertThat(draft.text.toString()).isEqualTo("Please water the plants today")
        assertThat(draft.selection).isEqualTo(TextRange(23))
        assertThat(voice.heard).isNull()
        rule.onNodeWithContentDescription("Added to your message: water the plants").assertExists()
        rule.mainClock.advanceTimeBy(6_000)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Added to your message: water the plants").assertDoesNotExist()
        // In place of what is selected.
        draft.edit { selection = TextRange(7, 23) }
        voice = voice.copy(heard = "call")
        rule.waitForIdle()
        assertThat(draft.text.toString()).isEqualTo("Please call today")
        assertThat(log).isEmpty()
    }

    @Test
    fun `also into a sent message that is being changed`() {
        launch()
        rule.onNodeWithText("Water plants").performTouchInput { longClick() }
        rule.onNodeWithText("Edit").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Speak").assertIsDisplayed()
        voice = voice.copy(heard = "tomorrow")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Send").performClick()
        assertThat(log).containsExactly("edit Water plants tomorrow")
    }

    @Test
    fun `each reason has what helps`() {
        launch()
        val other = VoiceChoice.Listen(Recognizer.SpeechApp("app", "Speech app"), "de-DE")
        voice = voice.copy(problem = VoiceProblem.Language("de-DE", Recognizer.OnPhone, other = other))
        rule.waitForIdle()
        rule.onNodeWithText("Your phone cannot write down German (Germany) yet.").assertIsDisplayed()
        rule.onNodeWithText("Download").performClick()
        rule.onNodeWithText("Use “Speech app”").performClick()
        voice = voice.copy(problem = VoiceProblem.Permission(blocked = false))
        rule.waitForIdle()
        rule.onNodeWithText("Allow microphone").performClick()
        voice = voice.copy(problem = VoiceProblem.Permission(blocked = true))
        rule.waitForIdle()
        rule.onNodeWithText("Open app settings").performClick()
        voice = voice.copy(problem = VoiceProblem.Unreachable)
        rule.waitForIdle()
        rule.onNodeWithText("Retry").performClick()
        assertThat(log).containsExactly("load", "other", "speak", "settings", "speak").inOrder()
    }

    @Test
    fun `an answer can be read aloud and stopped, a question cannot`() {
        val answer = ChatMessageUi("a", fromUser = false, text = "Water them daily.")
        var reading by mutableStateOf(ReadingUi(possible = true))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ChatScreen(
                    ChatUiState(
                        loading = false,
                        title = "T",
                        modelName = "Sonnet",
                        messages = listOf(question, answer)
                    ),
                    ChatActions(
                        onMessage = { m, a -> log += "$a ${m.id}" },
                        onStopReading = { log += "stop" },
                        onOpenVoices = { log += "voices" }
                    ),
                    aloud = reading
                )
            }
        }
        rule.onNodeWithText("Water plants").performTouchInput { longClick() }
        rule.onNodeWithText("Read aloud").assertDoesNotExist()
        rule.onNodeWithText("Copy").performClick()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Read aloud").performClick()

        reading = ReadingUi(true, SpeakerState.Reading("a"))
        rule.waitForIdle()
        rule.onNodeWithText("Reading aloud").assertIsDisplayed()
        // Nobody talks over the voice.
        assertThat(rule.onAllNodes(liveRegions).fetchSemanticsNodes()).isEmpty()
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Stop reading").performClick()

        reading = ReadingUi(true, SpeakerState.NoVoice("zh"))
        rule.waitForIdle()
        rule.onNodeWithText("Your phone has no voice for Chinese that works without the internet.").assertIsDisplayed()
        rule.onNodeWithText("Voices").performClick()
        rule.onNodeWithText("Close").performClick()
        assertThat(log).containsExactly("COPY q", "READ_ALOUD a", "stop", "STOP_READING a", "voices", "stop").inOrder()
    }

    @Test
    fun `Chinese has one name, however a recognizer writes it`() {
        val names = listOf("zh-CN", "cmn-Hans-CN", "zh_CN", "zh-Hans-CN").map { languageName(it, Locale.ENGLISH) }
        assertThat(names.toSet()).containsExactly("Chinese (China)")
        assertThat(languageName("zh-Hant-TW", Locale.ENGLISH)).isEqualTo("Chinese (Taiwan)")
        assertThat(languageName("sr-Latn-RS", Locale.ENGLISH)).contains("Latin")
        assertThat(languageName("en-GB", Locale.ENGLISH)).isEqualTo("English (United Kingdom)")
    }

    @Test
    fun `the settings say who listens, or why nobody does`() {
        val turns = mutableListOf<Boolean>()
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Column { VoiceRows(VoiceUi(voice, onTurn = { turns += it }, onLanguage = { log += "language $it" })) }
            }
        }
        rule.onNodeWithText("On your phone, without the internet").assertIsDisplayed()
        rule.onNodeWithText("Speak instead of typing").performClick()
        rule.onNodeWithText("Language you speak").assertIsDisplayed()
        voice = voice.copy(recognizers = emptyList())
        rule.waitForIdle()
        rule.onNodeWithText("This phone has no speech recognition").assertIsDisplayed()
        rule.onNodeWithText("Speak instead of typing").assertIsNotEnabled()
        rule.onNodeWithText("Language you speak").assertDoesNotExist()
        assertThat(turns).containsExactly(false)
    }
}
