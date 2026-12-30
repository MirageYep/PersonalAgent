package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.navigation.CupcakeApp
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A chat teaches the app something; it shows up in the chat, in Memory, and in the next chat's prompt. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp-xhdpi")
class MemoryFlowUiTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<HiltTestActivity>()

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var scheduler: FakeMemoryScheduler

    @Inject lateinit var extractor: MemoryExtractor

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var personas: PersonaRepository

    @Inject lateinit var settings: SettingsRepository

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** A chat in Home's place has no arrow. */
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    /** The capsule names its model once it is used. */
    private fun awaitModel() {
        rule.onNode(hasSetTextAction()).performClick()
        await(hasContentDescription("Model: Claude Sonnet 5.5", substring = true))
    }

    private fun send(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.onNodeWithContentDescription("Send").performClick()
    }

    @Test
    fun `from one chat to the next`() {
        hilt.inject()
        runBlocking {
            personas.ensureBuiltins()
            providers.saveProvider(testProvider())
            providers.setApiKey("p1", "sk-test-flow")
            models.saveModels(listOf(testModel()))
            settings.update { it.copy(activeModelRef = "m1") }
        }
        rule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
        awaitModel()
        send("I am training for a half marathon")
        await(hasText("A short title"))
        rule.waitUntil(10_000) { scheduler.scheduled.isNotEmpty() }
        gateway.completion =
            """{"operations":[{"op":"ADD","type":"GOAL","content":"User trains for a half marathon","evidence":"m1"}]}"""
        assertThat(runBlocking { extractor.run(scheduler.scheduled.last()) }).isEqualTo(MemoryExtractor.Outcome.DONE)
        await(hasText("Remembered: User trains for a half marathon"))

        back()
        awaitModel()
        // Incognito first, from the plus: nothing is sent along.
        rule.onNodeWithContentDescription("Add to message").performClick()
        rule.onNodeWithText("Incognito").performClick()
        await(hasContentDescription("Turn off incognito"))
        send("Half marathon tips?")
        // The chat goes on with it, and its capsule rests.
        await(hasText("Half marathon tips?"))
        await(hasContentDescription("Incognito on"))
        rule.waitUntil(10_000) { gateway.streamed.size == 2 }
        assertThat(gateway.streamed.last().second.system).doesNotContain("half marathon")

        // The next chat starts from the settings again.
        back()
        awaitModel()
        assertThat(rule.onAllNodes(hasContentDescription("Turn off incognito")).fetchSemanticsNodes()).isEmpty()
        send("What should I eat?")
        await(hasText("Used 1 memory"))
        assertThat(gateway.streamed.last().second.system).contains("- User trains for a half marathon [goal, ")

        back()
        rule.onNodeWithContentDescription("Memory").performClick()
        await(hasText("User trains for a half marathon"))
    }
}
