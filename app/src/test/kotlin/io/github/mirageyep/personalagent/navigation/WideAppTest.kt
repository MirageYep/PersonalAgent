package io.github.mirageyep.personalagent.navigation

import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The whole app with two panes (PLAN §9.6.6). */
@RunWith(AndroidJUnit4::class)
@HiltAndroidTest
@Config(application = HiltTestApplication::class, qualifiers = WIDE)
class WideAppTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<HiltTestActivity>()

    @Inject lateinit var chats: ConversationRepository

    private var request by mutableStateOf<LaunchRequest?>(null)
    private var locked by mutableStateOf(false)

    private fun launch(vararg titles: String) {
        hilt.inject()
        titles.forEach(::chat)
        show(rule.activity)
        rule.waitForIdle()
    }

    /** Always from here: what was saved is found again by its place in the code. */
    private fun show(activity: HiltTestActivity) = activity.runOnUiThread {
        activity.setContent {
            CupcakeTheme(reduceMotion = true) {
                CupcakeApp(request = request, onRequestConsumed = { request = null }, locked = locked)
            }
        }
    }

    /** Its title is its id. */
    private fun chat(title: String) = runBlocking {
        chats.saveConversation(
            Conversation(
                id = title,
                title = title,
                titleSource = TitleSource.USER,
                personaId = null,
                modelOverrideRef = null,
                effortOverride = null,
                activeLeafId = null,
                pinned = false,
                archived = false,
                incognito = false,
                memoryCursorMessageId = null,
                createdAt = 1,
                updatedAt = 1,
                lastMessageAt = 1
            )
        )
    }

    private val inLeft = hasAnyAncestor(hasTestTag("left pane"))
    private val inRight = hasAnyAncestor(hasTestTag("right pane"))

    private fun left(text: String) = await { rule.onNode(hasText(text) and inLeft) }

    private fun right(text: String) = await { rule.onNode(hasText(text) and inRight) }

    private fun await(node: () -> SemanticsNodeInteraction): SemanticsNodeInteraction {
        rule.waitUntil(10_000) { runCatching { node().assertExists() }.isSuccess }
        return node()
    }

    /** Its button is above the chats, right of the archive. */
    private fun settings() = await { rule.onNode(hasContentDescription("Settings") and inLeft) }

    private fun rightArrow() = rule.onNode(hasContentDescription("Back") and inRight)

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private val rightField get() = rule.onNode(hasSetTextAction() and inRight)

    private fun atHome() = await { rule.onNode(hasContentDescription("Memory") and inRight) }

    @Test
    fun `the chats stand beside Home, and the open one is marked`() {
        launch("Garden", "Oslo")
        atHome()
        rule.onNodeWithContentDescription("Chats").assertDoesNotExist()
        left("Garden").performClick()
        right("Garden").assertIsDisplayed()
        left("Garden").assertIsDisplayed()
        rule.onNode(hasText("Garden") and hasClickAction() and inLeft).assertIsSelected()
        rightArrow().assertDoesNotExist()
        // Ten chats are not ten steps.
        left("Oslo").performClick()
        right("Oslo")
        rule.onNode(isSelected() and inLeft).assert(hasText("Oslo"))
        back()
        atHome()
        rule.onNode(isSelected() and inLeft).assertDoesNotExist()
    }

    @Test
    fun `Settings stand beside their pages, and are no step of their own`() {
        launch()
        settings().performClick()
        right("Choose a setting")
        left("Usage").performScrollTo().performClick()
        right("Usage")
        rule.onNode(hasText("Usage") and inLeft).assertIsSelected()
        rightArrow().assertDoesNotExist()
        left("Appearance").performScrollTo().performClick()
        right("Wallpaper colors")
        back()
        atHome()

        // The arrow at the left closes Settings, however deep the right side is.
        settings().performClick()
        left("Open-source licenses").performScrollTo().performClick()
        right("Open-source licenses")
        rightArrow().assertDoesNotExist()
        rule.onNode(hasContentDescription("Back") and inLeft).performClick()
        atHome()
    }

    @Test
    fun `an editor takes the whole window`() {
        launch()
        settings().performClick()
        left("Personas").performScrollTo().performClick()
        right("Personas")
        rule.onNodeWithContentDescription("New persona").performClick()
        await { rule.onNodeWithText("New persona") }
        rule.onNodeWithTag("left pane").assertDoesNotExist()
        back()
        right("Personas")
        left("Usage").assertExists()
    }

    @Test
    fun `half a message waits in its chat`() {
        launch("Garden", "Oslo")
        left("Garden").performClick()
        right("Garden")
        rightField.performTextInput("Half a thought")
        left("Oslo").performClick()
        right("Oslo")
        rule.onNodeWithText("Half a thought").assertDoesNotExist()
        rightField.performTextInput("Another")
        left("Garden").performClick()
        right("Half a thought")
        left("Oslo").performClick()
        right("Another")
    }

    @Test
    fun `deleting the open chat leads Home, and Undo brings only the row back`() {
        launch("Garden", "Oslo")
        left("Garden").performClick()
        right("Garden")
        left("Garden").performTouchInput { longClick() }
        await { rule.onNodeWithText("Delete") }.performClick()
        atHome()
        await { rule.onNodeWithText("Undo") }.performClick()
        left("Garden")
        atHome()
    }

    @Test
    fun `behind the lock neither pane is there, and both come back`() {
        launch("Garden")
        left("Garden").performClick()
        right("Garden")
        rightField.performTextInput("Half a thought")
        locked = true
        await { rule.onNodeWithText("Cupcake is locked") }
        assertThat(rule.onAllNodesWithText("Garden").fetchSemanticsNodes()).isEmpty()
        rule.onNodeWithTag("left pane").assertDoesNotExist()
        locked = false
        right("Half a thought")
        left("Garden")
    }

    @Test
    fun `a narrower window shows the page alone, and nothing is lost`() {
        launch("Garden", "Oslo")
        await { rule.onNode(hasSetTextAction() and inLeft) }.performTextInput("Gar")
        await { rule.onNode(hasText("Garden") and hasClickAction() and inLeft) }.performClick()
        right("Garden")
        rightField.performTextInput("Half a thought")
        resize("w411dp-h891dp-mdpi")
        await { rule.onNodeWithText("Half a thought") }
        rule.onNodeWithTag("left pane").assertDoesNotExist()
        // It stands in Home's place, with the chats at its side.
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
        rule.onNodeWithContentDescription("Chats").assertIsDisplayed()
        resize(WIDE)
        right("Half a thought")
        // The search goes on.
        left("Gar")
    }

    @Test
    fun `a chat asked for from outside opens at the right`() {
        launch("Garden")
        settings().performClick()
        right("Choose a setting")
        request = LaunchRequest.OpenChat("Garden", null)
        right("Garden")
        rule.onNode(hasText("Garden") and hasClickAction() and inLeft).assertIsSelected()
    }

    /** As after unfolding: the activity is made anew. */
    private fun resize(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        rule.activityRule.scenario.recreate()
        rule.activityRule.scenario.onActivity(::show)
        rule.waitForIdle()
    }
}

private const val WIDE = "w1280dp-h800dp-mdpi"
