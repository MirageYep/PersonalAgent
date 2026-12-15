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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.component.TabTopBar
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class TabHostTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var tab by mutableStateOf<NavKey>(TodayKey)
    private lateinit var drawer: DrawerState

    private fun launch() = rule.setContent {
        drawer = rememberDrawerState(DrawerValue.Closed)
        CupcakeTheme {
            TabHost(
                current = tab,
                onSelect = { tab = it },
                drawerState = drawer,
                drawer = { Text("Chats in the drawer", Modifier.testTag("drawer")) }
            ) { key ->
                Column(Modifier.fillMaxSize().testTag("page $key")) {
                    TabTopBar(title = "Page $key")
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        repeat(40) { Text("$key line $it", Modifier.height(48.dp)) }
                    }
                }
            }
        }
    }

    private fun page(key: NavKey): DpRect = rule.onNodeWithTag("page $key").getUnclippedBoundsInRoot()

    private fun bar(): DpRect = rule.onNodeWithText("Memory").getUnclippedBoundsInRoot()

    /** Taps a tab and stops in the middle of the change. */
    private fun startChange(label: String) {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(label).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(80)
    }

    private fun finishChange() {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun `pages slide in the order of the bar while the bar stays`() {
        launch()
        val corner = bar()
        startChange("Tasks")
        assertThat(page(TodayKey).left).isLessThan(0.dp)
        assertThat(page(TasksKey).left).isGreaterThan(0.dp)
        assertThat(bar()).isEqualTo(corner)
        finishChange()
        assertThat(page(TasksKey).left).isEqualTo(0.dp)
        rule.onNodeWithTag("page $TodayKey").assertDoesNotExist()
        assertThat(bar()).isEqualTo(corner)

        startChange("Today")
        assertThat(page(TasksKey).left).isGreaterThan(0.dp)
        assertThat(page(TodayKey).left).isLessThan(0.dp)
        finishChange()
        assertThat(bar()).isEqualTo(corner)
    }

    @Test
    fun `the drawer covers three quarters of the screen and Back closes it`() {
        launch()
        rule.runOnIdle { runBlocking { drawer.snapTo(DrawerValue.Open) } }
        rule.waitForIdle()
        rule.onNodeWithText("Chats in the drawer").assertIsDisplayed()
        val sheet = rule.onNodeWithTag("drawer").getUnclippedBoundsInRoot()
        assertThat(sheet.left).isEqualTo(0.dp)
        // The sheet is 411 × 0.75 wide; its content starts at its edge.
        val bounds = rule.onNodeWithTag("drawer sheet").getUnclippedBoundsInRoot()
        assertThat((bounds.right - bounds.left).value.toDouble()).isWithin(1.0).of(411 * 0.75)

        val back = rule.activity.onBackPressedDispatcher
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        assertThat(drawer.isClosed).isTrue()
        rule.onNodeWithText("Today").assertIsSelected()
    }

    @Test
    fun `a change can be reversed or overtaken while it runs`() {
        launch()
        startChange("Tasks")
        val halfway = page(TodayKey).left
        startChange("Today")
        // It turns around where it is instead of starting over.
        assertThat(page(TodayKey).left).isIn(Range.open(halfway - 200.dp, 0.dp))
        listOf("Tasks", "Memory", "Tasks", "Today", "Memory").forEach(::startChange)
        finishChange()
        rule.onNodeWithText("Memory").assertIsSelected()
        assertThat(page(MemoryKey).left).isEqualTo(0.dp)
        listOf(TodayKey, TasksKey).forEach { rule.onNodeWithTag("page $it").assertDoesNotExist() }
    }

    @Test
    fun `a tab keeps its place, and Back leads to Today first`() {
        launch()
        rule.onNodeWithText("Tasks").performClick()
        rule.onNodeWithText("$TasksKey line 30").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Memory").performClick()
        rule.onNodeWithText("$MemoryKey line 0").assertIsDisplayed()
        rule.onNodeWithText("Tasks").performClick()
        rule.onNodeWithText("$TasksKey line 30").assertIsDisplayed()

        val back = rule.activity.onBackPressedDispatcher
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Today").assertIsSelected()
        // Nothing left to go back to: the system leaves the app.
        rule.runOnUiThread { assertThat(back.hasEnabledCallbacks()).isFalse() }
    }
}
