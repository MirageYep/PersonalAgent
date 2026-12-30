package io.github.mirageyep.personalagent.feature

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.provider.HeaderDraft
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.feature.memory.ProfileScreen
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingActions
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingScreen
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingStep
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingUiState
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorScreen
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorState
import io.github.mirageyep.personalagent.feature.providers.ModelDraft
import io.github.mirageyep.personalagent.feature.providers.ModelEditorScreen
import io.github.mirageyep.personalagent.feature.providers.ModelEditorUiState
import io.github.mirageyep.personalagent.feature.providers.ModelsSection
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorScreen
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorUiState
import io.github.mirageyep.personalagent.testing.testModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Whoever types faster than the view model answers loses no letter, in none of the editors (DEC-040). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h1600dp")
class FastTypingTest {
    @get:Rule
    val rule = createComposeRule()

    /** The state of a view model: a change counts at once, but the screen learns of it only with [arrive]. */
    private class Late<T>(start: T) {
        var model = start
            private set
        var shown by mutableStateOf(start)
            private set

        fun change(transform: (T) -> T) {
            model = transform(model)
        }

        fun arrive() {
            shown = model
        }
    }

    /** Letter by letter, in place of what is there. */
    private fun type(label: String, text: String, index: Int = 0) {
        val field = rule.onAllNodes(hasText(label) and hasSetTextAction())[index]
        field.performScrollTo()
        field.performTextClearance()
        text.forEach { field.performTextInput(it.toString()) }
    }

    /** What came late changes nothing either. */
    private fun <T> Late<T>.settle(): T {
        rule.waitForIdle()
        val typed = model
        rule.runOnIdle { arrive() }
        rule.waitForIdle()
        assertThat(model).isEqualTo(typed)
        return typed
    }

    @Test
    fun persona() {
        val late = Late(BuiltinPersonas.all(0).first())
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                PersonaEditorScreen(PersonaEditorState(loading = false, draft = late.shown), late::change, {}, {})
            }
        }
        type("Icon", "ab")
        type("Name", "Baker")
        type("Instructions", "Bakes.")
        type("Greeting on Today", "Hello")
        val p = late.settle()
        assertThat(listOf(p.glyph, p.name, p.systemPrompt, p.greeting))
            .containsExactly("ab", "Baker", "Bakes.", "Hello").inOrder()
    }

    @Test
    fun `about you`() {
        val late = Late(UserProfile(preferredName = "Alex", location = "Berlin"))
        rule.setContent { CupcakeTheme(reduceMotion = true) { ProfileScreen(late.shown, late::change, onBack = {}) } }
        type("What to call you", "Robin")
        type("Pronouns", "they/them")
        type("Your language", "English")
        type("Location", "Lyon")
        type("Time zone", "Europe/Paris")
        type("Occupation", "Baker")
        type("Interests", "Bread")
        type("How should replies sound?", "Short.")
        type("Anything else", "No nuts.")
        assertThat(late.settle()).isEqualTo(
            UserProfile(
                preferredName = "Robin",
                pronouns = "they/them",
                language = "English",
                location = "Lyon",
                timeZoneId = "Europe/Paris",
                occupation = "Baker",
                interests = "Bread",
                responseStyle = "Short.",
                anythingElse = "No nuts."
            )
        )
    }

    @Test
    fun `about you, in the first-run steps`() {
        val late = Late(UserProfile(location = "Berlin"))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                OnboardingScreen(
                    OnboardingUiState(step = OnboardingStep.ABOUT, profile = late.shown),
                    OnboardingActions(onProfile = late::change)
                )
            }
        }
        type("What to call you", "Robin")
        type("Pronouns", "they/them")
        type("How should replies sound?", "Short.")
        assertThat(late.settle()).isEqualTo(
            UserProfile(
                preferredName = "Robin",
                pronouns = "they/them",
                location = "Berlin",
                responseStyle = "Short."
            )
        )
    }

    @Test
    fun provider() {
        val late =
            Late(
                ProviderDraft(
                    name = "Relay",
                    apiFormat = ApiFormat.OPENAI_CHAT,
                    baseUrl = "https://relay.example/v1",
                    authScheme = AuthScheme.CUSTOM_HEADER,
                    headers = listOf(HeaderDraft("X-One", "1"), HeaderDraft("X-Two", "2"))
                )
            )
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ProviderEditorScreen(
                    state = ProviderEditorUiState(loading = false, draft = late.shown),
                    onClose = {},
                    onEdit = { _, transform -> late.change(transform) },
                    onFormat = {},
                    onSave = {},
                    onTest = {},
                    onPasteKey = {},
                    onOpenKeyHelp = {},
                    initiallyAdvanced = true
                )
            }
        }
        // The headers have fields with this label too.
        type("Name", "Mine")
        type("Base URL", "https://a.example")
        type("Header name", "X-Key")
        type("API key", "sk-test-1")
        type("Name", "X-A", index = 1)
        type("Value", "first", index = 0)
        type("Name", "X-B", index = 2)
        type("Value", "second", index = 1)
        type("Model ID", "my-model")
        type("Chat path", "/chat")
        type("Models path", "/list")
        type("Extra JSON body", "{}")
        type("Stream idle timeout (seconds)", "12a34")
        val d = late.settle()
        assertThat(listOf(d.name, d.baseUrl, d.authHeaderName, d.apiKeyInput))
            .containsExactly("Mine", "https://a.example", "X-Key", "sk-test-1").inOrder()
        assertThat(d.headers).containsExactly(HeaderDraft("X-A", "first"), HeaderDraft("X-B", "second")).inOrder()
        assertThat(listOf(d.chatPath, d.modelsPath, d.extraBodyText, d.timeoutSecText))
            .containsExactly("/chat", "/list", "{}", "1234").inOrder()
        assertThat(d.newModelId).isEqualTo("my-model")
    }

    @Test
    fun `a provider's models as code`() {
        val late = Late(ProviderDraft(modelsCode = ""))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelsSection(late.shown, showProblem = true, { _, t -> late.change(t) }, {}, {})
                }
            }
        }
        val code = """[{"id": "a", "thinkingLevels": ["own"]}]"""
        type("Models as JSON", code)
        val d = late.settle()
        assertThat(d.modelsCode).isEqualTo(code)
        assertThat(d.models).containsExactly(ModelEntry("a", levels = listOf(ReasoningEffort.of("own")!!)))
    }

    @Test
    fun model() {
        val late = Late(ModelDraft.from(testModel(pricing = ModelPricing(2.0, 10.0))))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ModelEditorScreen(ModelEditorUiState(loading = false, draft = late.shown), late::change, {}, {})
            }
        }
        type("Display name", "Large")
        type("Context window (tokens)", "12-000")
        type("Max output (tokens)", "4096")
        type("Input $/M tokens", "1.25")
        type("Output $/M tokens", "5.5")
        type("Cache read $/M", "0.1")
        type("Cache write $/M", "2")
        val d = late.settle()
        assertThat(listOf(d.name, d.context, d.maxOutput, d.priceIn, d.priceOut, d.priceCacheRead, d.priceCacheWrite))
            .containsExactly("Large", "12000", "4096", "1.25", "5.5", "0.1", "2").inOrder()
    }
}
