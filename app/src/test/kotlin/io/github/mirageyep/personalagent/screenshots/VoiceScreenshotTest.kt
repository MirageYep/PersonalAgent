package io.github.mirageyep.personalagent.screenshots

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceSheetContent
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage.State
import io.github.mirageyep.personalagent.domain.speech.VoiceChoice
import io.github.mirageyep.personalagent.domain.speech.VoiceLanguages
import io.github.mirageyep.personalagent.feature.attachments.PlusMenu
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.home.Greeting
import io.github.mirageyep.personalagent.feature.home.TodayScreen
import io.github.mirageyep.personalagent.feature.home.TodayUiState
import io.github.mirageyep.personalagent.feature.settings.ChatSettingsScreen
import io.github.mirageyep.personalagent.feature.voice.ReadingUi
import io.github.mirageyep.personalagent.feature.voice.VoicePhase
import io.github.mirageyep.personalagent.feature.voice.VoiceProblem
import io.github.mirageyep.personalagent.feature.voice.VoiceSheetContent
import io.github.mirageyep.personalagent.feature.voice.VoiceState
import io.github.mirageyep.personalagent.feature.voice.VoiceUi
import io.github.mirageyep.personalagent.feature.voice.voiceLanguageChoices
import io.github.mirageyep.personalagent.navigation.HomeHost
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w360dp-h740dp-xhdpi")
class VoiceScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val options =
        RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))

    private fun snap(name: String, darkTheme: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, dynamicColor = false, reduceMotion = true) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    content = content
                )
            }
        }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)
    }

    private val app = Recognizer.SpeechApp("app", "Speech Services")
    private val on = VoiceState(on = true, recognizers = listOf(Recognizer.OnPhone))
    private val listening =
        on.copy(
            phase = VoicePhase.LISTENING,
            language = "en-US",
            partial = "and remind me to water the plants before we leave on Friday"
        )
    private val languages =
        VoiceLanguages(
            listOf(SpeechLanguage("en-US", State.READY), SpeechLanguage("zh-CN", State.LOADABLE)),
            listOf(SpeechLanguage("de-DE", State.ONLINE), SpeechLanguage("fr-FR", State.READY))
        )

    @Composable
    private fun Chat(voice: VoiceState, draft: String = "", reading: ReadingUi = ReadingUi()) = ChatScreen(
        ChatUiState(
            loading = false,
            title = "Packing list",
            modelName = "Claude Sonnet 5.5",
            messages =
                listOf(
                    ChatMessageUi("1", fromUser = true, text = "What do I pack for four days in Oslo?"),
                    ChatMessageUi("2", fromUser = false, text = "A warm coat, boots and an umbrella.")
                )
        ),
        ChatActions(),
        draft = TextFieldState(draft),
        voice = VoiceUi(voice, level = { 0.7f }),
        aloud = reading
    )

    @Composable
    private fun Sheet(who: Recognizer) =
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { VoiceSheetContent(who, {}, {}) }

    @Test
    fun voice_sheet_phone() = snap("voice_sheet_phone") { Sheet(Recognizer.OnPhone) }

    @Test
    fun voice_sheet_app() = snap("voice_sheet_app") { Sheet(app) }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun voice_sheet_app_zh() = snap("voice_sheet_app_zh") { Sheet(app) }

    @Test
    fun voice_sheet_app_fontScale2() = snap("voice_sheet_app_font2x", fontScale = 2f) { Sheet(app) }

    @Test
    fun voice_languages() = snap("voice_languages") {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ChoiceSheetContent(
                stringResource(R.string.voice_language),
                voiceLanguageChoices(on.copy(languages = languages)),
                null,
                {}
            )
        }
    }

    @Test
    fun chat_voice() = snap("chat_voice") { Chat(on) }

    @Test
    fun chat_listening() = snap("chat_listening") { Chat(listening, "Thanks! Add sunglasses") }

    @Test
    fun chat_listening_starting() = snap("chat_listening_starting") {
        Chat(on.copy(phase = VoicePhase.STARTING, language = "en-US"))
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-night-xhdpi")
    fun chat_listening_dark() = snap("chat_listening_dark", darkTheme = true) { Chat(listening) }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h740dp-xhdpi")
    fun chat_listening_zh() = snap("chat_listening_zh") {
        Chat(listening.copy(language = "zh-CN", partial = "明天上午十点提醒我给植物浇水"))
    }

    @Test
    fun chat_listening_fontScale2() = snap("chat_listening_font2x", fontScale = 2f) { Chat(listening) }

    @Test
    fun chat_voice_language_missing() = snap("chat_voice_language_missing") {
        Chat(
            on.copy(
                problem =
                    VoiceProblem.Language("de-DE", Recognizer.OnPhone, other = VoiceChoice.Listen(app, "de-DE"))
            )
        )
    }

    private val reading = ReadingUi(possible = true, state = SpeakerState.Reading("2"))

    @Test
    fun chat_reading() = snap("chat_reading") { Chat(on, reading = reading) }

    @Test
    fun chat_reading_no_voice_fontScale2() = snap("chat_reading_no_voice_font2x", fontScale = 2f) {
        Chat(on, reading = reading.copy(state = SpeakerState.NoVoice("zh")))
    }

    private val today =
        TodayUiState(
            Greeting.Morning,
            modelName = "Claude Sonnet 5.5",
            efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
            effort = ReasoningEffort.HIGH
        )

    @Test
    fun today_listening() = snap("today_listening") {
        HomeHost { TodayScreen(today, voice = VoiceUi(listening, level = { 0.7f })) }
    }

    /** Three buttons and both chips on a narrow phone. */
    @Test
    fun today_voice_fontScale2() = snap("today_voice_font2x", fontScale = 2f) {
        HomeHost { TodayScreen(today, voice = VoiceUi(on)) }
    }

    @Test
    fun chat_settings_voice() = snap("chat_settings_voice") {
        ChatSettingsScreen(
            AppSettings(voiceInput = true),
            {},
            {},
            voice = VoiceUi(on.copy(listener = app, languages = languages))
        )
    }

    @Test
    fun plus_bubble_speak() {
        composeRule.setContent {
            CupcakeTheme(darkTheme = false, dynamicColor = false, reduceMotion = true) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) {
                    PlusMenu({}, {}, terminal = false, onTerminal = {}, onSpeak = {})
                }
            }
        }
        composeRule.onNodeWithContentDescription("Add to message").performClick()
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled("plus_bubble_speak")
        @OptIn(ExperimentalRoborazziApi::class)
        captureScreenRoboImage("src/test/screenshots/plus_bubble_speak.png", roborazziOptions = options)
    }
}
