package io.github.mirageyep.personalagent.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.designsystem.theme.Durations
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.core.ui.markdown.CodeBlock
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class HomeHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var chats: SidePageState
    private lateinit var tasks: SidePageState
    private lateinit var code: ScrollState
    private var covered = false
    private var closed = 0

    /** The chat in Home's place. */
    private var chat by mutableStateOf<String?>(null)

    private fun launch(direction: LayoutDirection = LayoutDirection.Ltr) = rule.setContent {
        chats = rememberSidePageState()
        tasks = rememberSidePageState()
        code = rememberScrollState()
        CupcakeTheme {
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalChatInHome provides chat?.let { id -> NavEntry<NavKey>(ChatKey(id)) { Lines(id) } }
            ) {
                HomeHost(
                    chatsState = chats,
                    tasksState = tasks,
                    chats = { Lines("Chat") },
                    tasks = { Lines("Task") },
                    onCloseChat = {
                        closed++
                        chat = null
                    }
                ) {
                    covered = LocalPageCovered.current
                    Lines("Home line")
                }
            }
        }
    }

    @Composable
    private fun Lines(name: String) {
        // Lost, unless whoever draws it keeps its state.
        var clicks by rememberSaveable { mutableStateOf(0) }
        Column(Modifier.fillMaxSize().testTag(name).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().testTag("$name code").horizontalScroll(code)) {
                Text("A line of code that is far longer than the screen is wide", Modifier.width(900.dp))
            }
            CodeBlock("val pace = 5", language = null, CodeTextStyle, highlightDispatcher = null)
            Text("$name: $clicks clicks", Modifier.testTag("$name counter").focusable())
            TextButton(onClick = { clicks++ }) { Text("Click $name") }
            repeat(40) { Text("$name $it", Modifier.height(48.dp)) }
        }
    }

    private val home get() = rule.onNodeWithTag("Home line")

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.coversTheScreen() {
        val page = getUnclippedBoundsInRoot()
        assertThat(page.left).isEqualTo(0.dp)
        assertThat((page.right - page.left).value.toDouble()).isWithin(1.0).of(411.0)
    }

    @Test
    fun `a swipe toward the start brings the tasks over the whole screen, and Back takes them away`() {
        launch()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        home.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
        assertThat(covered).isTrue()
        assertThat(chats.isVisible).isFalse()
        rule.onNodeWithTag("tasks page").coversTheScreen()
        rule.onNodeWithText("Task 0").assertIsDisplayed()

        back()
        assertThat(tasks.isOpen).isFalse()
        assertThat(covered).isFalse()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        // Nothing left to go back to: the system leaves the app.
        rule.runOnUiThread { assertThat(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()).isFalse() }
    }

    @Test
    fun `a swipe toward the end brings the chats over the whole screen, and Back or a swipe takes them away`() {
        launch()
        rule.onNodeWithTag("chats page").assertDoesNotExist()
        home.performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isTrue()
        assertThat(covered).isTrue()
        assertThat(tasks.isVisible).isFalse()
        rule.onNodeWithTag("chats page").coversTheScreen()
        rule.onNodeWithText("Chat 0").assertIsDisplayed()
        back()
        assertThat(chats.isOpen).isFalse()
        rule.onNodeWithTag("chats page").assertDoesNotExist()

        rule.runOnIdle { runBlocking { chats.snapTo(true) } }
        rule.onNodeWithTag("chats page").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isFalse()
        // The swipe that closed one neighbor did not bring the other.
        assertThat(tasks.isVisible).isFalse()
    }

    @Test
    fun `from right to left the neighbors change sides`() {
        launch(LayoutDirection.Rtl)
        home.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isTrue()
        rule.onNodeWithTag("chats page").coversTheScreen()
        back()
        home.performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun `in a wide window the chats are no page, and no swipe brings one`() {
        launch()
        home.performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(chats.isVisible).isFalse()
        rule.onNodeWithTag("chats page").assertDoesNotExist()
        // The tasks still come over Home.
        home.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    @Test
    fun `a chat takes Home's place between the neighbors, and Back closes it last`() {
        launch()
        rule.onNodeWithText("Click Home line").performClick()
        chat = "Garden"
        rule.waitForIdle()
        rule.onNodeWithText("Garden 0").assertIsDisplayed()
        rule.onNodeWithText("Home line 0").assertDoesNotExist()

        // Another one, chosen in the list: it is there when the page goes, and nothing moves below it.
        rule.onNodeWithTag("Garden").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isTrue()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { chat = "Oslo" }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(Durations.MEDIUM / 3L)
        rule.onNodeWithTag("Garden").assertDoesNotExist()
        rule.mainClock.autoAdvance = true

        // First the page, then the chat.
        back()
        assertThat(chats.isOpen).isFalse()
        assertThat(closed).isEqualTo(0)
        rule.onNodeWithText("Oslo 0").assertIsDisplayed()
        rule.onNodeWithTag("Oslo").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
        back()
        back()
        assertThat(closed).isEqualTo(1)
        // Home is as it was left.
        rule.onNodeWithText("Home line: 1 clicks").assertIsDisplayed()
        rule.runOnUiThread { assertThat(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()).isFalse() }
    }

    @Test
    fun `what scrolls sideways comes before the neighbors`() {
        launch()
        rule.onNodeWithTag("Home line code").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(code.value).isGreaterThan(0)
        assertThat(tasks.isVisible).isFalse()
        rule.onNodeWithTag("Home line code").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(code.value).isEqualTo(0)
        assertThat(chats.isVisible).isFalse()
    }

    @Test
    fun `a block of code that fits leaves the swipe to the neighbors`() {
        launch()
        val code = rule.onNodeWithText("val pace = 5").fetchSemanticsNode().boundsInRoot
        home.performTouchInput { swipe(code.center, Offset(right, code.center.y)) }
        rule.waitForIdle()
        assertThat(chats.isOpen).isTrue()
    }

    @Test
    fun `a slow device's swipe, all in one move, still opens the page`() {
        launch()
        fun move(widths: Float) {
            home.performTouchInput {
                down(center)
                moveBy(Offset(width * widths, 0f))
                up()
            }
            rule.waitForIdle()
        }
        move(-0.7f)
        assertThat(tasks.isOpen).isTrue()
        back()
        move(0.7f)
        assertThat(chats.isOpen).isTrue()
    }

    /** What a touchscreen sends while the app is busy: the points of a quick flick, all bundled into one move. */
    @OptIn(ExperimentalTestApi::class)
    private fun flick(widths: Float) {
        home.performTouchInput {
            down(center)
            updatePointerBy(0, Offset(width * widths, 0f))
            moveWithHistory(
                relativeHistoricalTimes = (1..11).map { (it - 12) * 8L },
                historicalCoordinates = (1..11).map { center + Offset(width * widths * it / 12, 0f) },
                delayMillis = 96
            )
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun `a flick that arrives in one piece opens the chats or the tasks, although it is far from half way`() {
        launch()
        flick(0.2f)
        assertThat(chats.isOpen).isTrue()
        assertThat(tasks.isVisible).isFalse()

        back()
        assertThat(chats.isOpen).isFalse()
        flick(-0.2f)
        assertThat(tasks.isOpen).isTrue()
        assertThat(chats.isVisible).isFalse()
    }

    /** A back gesture from the edge starts as a swipe. Once Android has recognized it, it cancels the touch. */
    @Test
    fun `a swipe that Android takes over for its back gesture opens nothing`() {
        launch()
        for (widths in listOf(0.15f, -0.15f, 0.6f, -0.6f)) {
            home.performTouchInput {
                down(center)
                repeat(6) { moveBy(Offset(width * widths / 6, 0f), delayMillis = 8) }
                cancel()
            }
            rule.waitForIdle()
            assertWithMessage("chats after $widths").that(chats.isOpen || chats.isVisible).isFalse()
            assertWithMessage("tasks after $widths").that(tasks.isOpen || tasks.isVisible).isFalse()
        }
    }

    @Test
    fun `a back gesture over a page closes this page and not the chat below it`() {
        launch()
        chat = "Garden"
        for ((page, tag) in listOf(chats to "chats page", tasks to "tasks page")) {
            // From the left edge and from the right.
            for (widths in listOf(0.15f, -0.15f)) {
                rule.runOnIdle { runBlocking { page.snapTo(true) } }
                rule.onNodeWithTag(tag).performTouchInput {
                    down(center)
                    repeat(6) { moveBy(Offset(width * widths / 6, 0f), delayMillis = 8) }
                    cancel()
                }
                rule.waitForIdle()
                assertWithMessage("$tag after $widths").that(page.progress).isEqualTo(1f)
                back()
                assertWithMessage("$tag after $widths and Back").that(page.isOpen).isFalse()
                assertThat(closed).isEqualTo(0)
            }
        }
    }

    /** As the emulator sends a swipe while it is busy: a stall, then the rest in a burst, almost all at one time. */
    @Test
    fun `a swipe whose points come in a burst still knows its direction`() {
        launch()
        for (widths in listOf(0.65f, -0.65f, 0.25f, -0.25f)) {
            for (late in listOf(10, 21)) {
                home.performTouchInput {
                    down(center - Offset(width * widths / 2, 0f))
                    for (i in 1..22) {
                        val delay = if (i < 4) {
                            8L
                        } else if (i == 4) {
                            60L
                        } else if (i == late) {
                            1L
                        } else {
                            0L
                        }
                        moveBy(Offset(width * widths / 22, 0f), delay)
                    }
                    up()
                }
                rule.waitForIdle()
                val page = if (widths > 0) chats else tasks
                assertWithMessage("$widths, point $late a moment later").that(page.isOpen).isTrue()
                back()
            }
        }
    }

    @Test
    fun `a finger that rests before it is lifted flings nothing`() {
        launch()
        home.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(width * 0.05f, 0f), delayMillis = 8) }
            advanceEventTime(200)
            up()
        }
        rule.waitForIdle()
        assertThat(chats.isOpen || chats.isVisible).isFalse()
    }

    @Test
    fun `the page follows a drag that goes on after Home has redrawn, and the other still swipes after`() {
        launch()
        home.performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.1f, 0f))
        }
        // The page is on the screen now, which redraws Home; the finger is still down.
        rule.waitForIdle()
        assertThat(tasks.isVisible).isTrue()
        home.performTouchInput {
            moveBy(Offset(-width * 0.3f, 0f))
            moveBy(Offset(-width * 0.3f, 0f))
            up()
        }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
        assertThat(tasks.progress).isEqualTo(1f)

        back()
        assertThat(tasks.isVisible).isFalse()
        home.performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isTrue()
    }

    @Test
    fun `a drag that turns around closes its page again and does not bring the other`() {
        launch()
        home.performTouchInput {
            down(center)
            moveBy(Offset(width * 0.3f, 0f))
            moveBy(Offset(-width * 0.7f, 0f), delayMillis = 400)
        }
        rule.waitForIdle()
        assertThat(chats.progress).isEqualTo(0f)
        assertThat(tasks.isVisible).isFalse()
        home.performTouchInput { up() }
        rule.waitForIdle()
        assertThat(chats.isOpen).isFalse()
        assertThat(tasks.isOpen).isFalse()
    }

    @Test
    fun `a page dragged all the way out still closes for good`() {
        launch()
        rule.runOnIdle { runBlocking { tasks.snapTo(true) } }
        val page = rule.onNodeWithTag("tasks page")
        page.performTouchInput {
            down(centerLeft + Offset(10f, 0f))
            moveBy(Offset(width * 1.2f, 0f))
        }
        rule.waitForIdle()
        page.performTouchInput { up() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isFalse()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        home.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    @Test
    fun `a short drag that is let go settles back`() {
        launch()
        for (step in listOf(-0.05f, 0.05f)) {
            home.performTouchInput {
                down(center)
                moveBy(Offset(width * step, 0f), delayMillis = 400)
                moveBy(Offset(width * step, 0f), delayMillis = 400)
                up()
            }
            rule.waitForIdle()
            assertThat(tasks.isVisible || tasks.isOpen).isFalse()
            assertThat(chats.isVisible || chats.isOpen).isFalse()
        }
    }

    @Test
    fun `a page keeps its place when a swipe closes it`() {
        launch()
        rule.runOnIdle { runBlocking { tasks.snapTo(true) } }
        rule.onNodeWithText("Task 30").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("tasks page").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isFalse()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        rule.runOnIdle { runBlocking { tasks.snapTo(true) } }
        rule.onNodeWithText("Task 30").assertIsDisplayed()
    }

    @Test
    fun `vertical drags still scroll Home`() {
        launch()
        home.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertThat(tasks.isVisible).isFalse()
        assertThat(chats.isVisible).isFalse()
        rule.onNodeWithText("Home line 0").assertIsNotDisplayed()
    }

    @Test
    fun `screen readers open the tasks with an action`() {
        launch()
        val actions =
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        rule.runOnUiThread { actions.single { it.label == "Tasks" }.action() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
        // Covered, Home is out of their reach.
        rule.onNodeWithText("Home line 0").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `with a keyboard the focus goes on in the page that covers Home`() {
        launch()
        rule.runOnIdle { runBlocking { chats.snapTo(true) } }
        rule.onRoot().performKeyInput { pressKey(Key.Tab) }
        rule.waitForIdle()
        rule.onNodeWithTag("Chat counter").assertIsFocused()
    }
}
