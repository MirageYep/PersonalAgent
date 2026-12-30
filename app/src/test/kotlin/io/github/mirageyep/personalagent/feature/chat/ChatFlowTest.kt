package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.navigation.CupcakeApp
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Today → first message → streamed reply → back to a listed thread, against Room and the fake gateway. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp-xhdpi")
class ChatFlowTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<HiltTestActivity>()

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var personas: PersonaRepository

    @Inject lateinit var settings: SettingsRepository

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitText(text: String) = await(hasText(text))

    private fun type(text: String) = rule.onNode(hasSetTextAction()).performTextInput(text)

    private fun click(description: String) = rule.onNodeWithContentDescription(description).performClick()

    @Test
    fun `first message opens a chat that stays reachable`() {
        hilt.inject()
        runBlocking {
            personas.ensureBuiltins()
            providers.saveProvider(testProvider())
            providers.setApiKey("p1", "sk-test-flow")
            models.saveModels(listOf(testModel()))
            settings.update { it.copy(activeModelRef = "m1") }
        }
        rule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }

        // The capsule names its model once it is used.
        rule.onNode(hasSetTextAction()).performClick()
        await(hasContentDescription("Model: Claude Sonnet 5.5", substring = true))
        type("Plan my week")
        click("Send")
        awaitText("Hello there.")
        awaitText("A short title")
        assertThat(gateway.streamed.single().second.system).contains("You are Companion")
        assertThat(gateway.streamed.single().first.provider.apiKey).isEqualTo("sk-test-flow")

        // A failure shows on the reply, and Retry recovers.
        val ok = gateway.reply
        gateway.reply = { throw LlmError.Overloaded(ErrorDetails(529), null) }
        type("And the weekend?")
        click("Send")
        awaitText("The provider is overloaded right now.")
        gateway.reply = ok
        rule.onNodeWithText("Retry").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Hello there.")).fetchSemanticsNodes().size == 2 }

        // The chat took Home's place, so the list of the chats is at its side.
        click("Chats")
        await(hasText("A short title") and hasClickAction())
        // Opening the page does not bring up the keyboard for search.
        rule.onNode(hasSetTextAction() and hasText("Search threads, messages and notes")).assertIsNotFocused()
        rule.onNodeWithText("A short title").performClick()
        awaitText("And the weekend?")
        rule.onNodeWithText("Plan my week").performScrollTo()
    }
}
