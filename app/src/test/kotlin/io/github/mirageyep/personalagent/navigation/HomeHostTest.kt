package io.github.mirageyep.personalagent.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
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

    private lateinit var drawer: DrawerState
    private lateinit var tasks: SidePageState

    private fun launch() = rule.setContent {
        drawer = rememberDrawerState(DrawerValue.Closed)
        tasks = rememberSidePageState()
        CupcakeTheme {
            HomeHost(
                drawerState = drawer,
                tasksState = tasks,
                drawer = { Text("Chats in the drawer", Modifier.testTag("drawer")) },
                tasks = {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        repeat(40) { Text("Task $it", Modifier.height(48.dp)) }
                    }
                }
            ) {
                Column(Modifier.fillMaxSize().testTag("home").verticalScroll(rememberScrollState())) {
                    repeat(40) { Text("Home line $it", Modifier.height(48.dp)) }
                }
            }
        }
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `a swipe toward the start brings the tasks over the whole screen, and Back takes them away`() {
        launch()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        rule.onNodeWithTag("home").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
        assertThat(drawer.isClosed).isTrue()
        val page = rule.onNodeWithTag("tasks page").getUnclippedBoundsInRoot()
        assertThat(page.left).isEqualTo(0.dp)
        assertThat((page.right - page.left).value.toDouble()).isWithin(1.0).of(411.0)
        rule.onNodeWithText("Task 0").assertIsDisplayed()

        back()
        assertThat(tasks.isOpen).isFalse()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
        // Nothing left to go back to: the system leaves the app.
        rule.runOnUiThread { assertThat(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()).isFalse() }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun `in a wide window there is no drawer, and no swipe brings it`() {
        launch()
        rule.onNodeWithTag("drawer").assertDoesNotExist()
        rule.onNodeWithTag("home").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(drawer.isClosed).isTrue()
        rule.onNodeWithTag("drawer").assertDoesNotExist()
        // The tasks still come over Home.
        rule.onNodeWithTag("home").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    @Test
    fun `a slow device's swipe, all in one move, still opens the tasks`() {
        launch()
        rule.onNodeWithTag("home").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.7f, 0f))
            up()
        }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    /** What a touchscreen sends while the app is busy: the points of a quick flick, all bundled into one move. */
    @OptIn(ExperimentalTestApi::class)
    private fun flick(widths: Float) {
        rule.onNodeWithTag("home").performTouchInput {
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
    fun `a flick that arrives in one piece opens the drawer or the tasks, although it is far from half way`() {
        launch()
        flick(0.2f)
        assertThat(drawer.isOpen).isTrue()
        assertThat(tasks.isVisible).isFalse()

        back()
        assertThat(drawer.isClosed).isTrue()
        flick(-0.2f)
        assertThat(tasks.isOpen).isTrue()
        assertThat(drawer.isClosed).isTrue()
    }

    @Test
    fun `the page follows a drag that goes on after Home has redrawn, and the drawer still swipes after`() {
        launch()
        val home = rule.onNodeWithTag("home")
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
        rule.onNodeWithTag("home").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(drawer.isOpen).isTrue()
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
        rule.onNodeWithTag("home").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isTrue()
    }

    @Test
    fun `a short drag toward the start that is let go settles back`() {
        launch()
        rule.onNodeWithTag("home").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.05f, 0f), delayMillis = 400)
            moveBy(Offset(-width * 0.05f, 0f), delayMillis = 400)
            up()
        }
        rule.waitForIdle()
        assertThat(tasks.isOpen).isFalse()
        rule.onNodeWithTag("tasks page").assertDoesNotExist()
    }

    @Test
    fun `a swipe toward the end on the tasks closes them, and the page keeps its place`() {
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
    fun `a swipe toward the end on Home opens the drawer over three quarters of the screen`() {
        launch()
        rule.onNodeWithTag("home").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertThat(drawer.isOpen).isTrue()
        assertThat(tasks.isVisible).isFalse()
        rule.onNodeWithText("Chats in the drawer").assertIsDisplayed()
        assertThat(rule.onNodeWithTag("drawer").getUnclippedBoundsInRoot().left).isEqualTo(0.dp)
        val bounds = rule.onNodeWithTag("drawer sheet").getUnclippedBoundsInRoot()
        assertThat((bounds.right - bounds.left).value.toDouble()).isWithin(1.0).of(411 * 0.75)

        back()
        assertThat(drawer.isClosed).isTrue()
    }

    @Test
    fun `vertical drags still scroll Home`() {
        launch()
        rule.onNodeWithTag("home").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertThat(tasks.isVisible).isFalse()
        assertThat(drawer.isClosed).isTrue()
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
}
