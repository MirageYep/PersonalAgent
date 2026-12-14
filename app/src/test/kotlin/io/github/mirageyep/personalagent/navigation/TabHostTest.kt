package io.github.mirageyep.personalagent.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
    private var settingsOpened = 0

    private fun launch() = rule.setContent {
        CupcakeTheme {
            TabHost(current = tab, onSelect = { tab = it }, onOpenSettings = { settingsOpened++ }) { key ->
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

    private fun settings(): DpRect = rule.onNodeWithContentDescription("Settings").getUnclippedBoundsInRoot()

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
    fun `pages slide in the order of the bar while the Settings button stays`() {
        launch()
        val corner = settings()
        startChange("Threads")
        assertThat(page(TodayKey).left).isLessThan(0.dp)
        assertThat(page(ThreadsKey).left).isGreaterThan(0.dp)
        assertThat(settings()).isEqualTo(corner)
        finishChange()
        assertThat(page(ThreadsKey).left).isEqualTo(0.dp)
        rule.onNodeWithTag("page $TodayKey").assertDoesNotExist()
        assertThat(settings()).isEqualTo(corner)

        startChange("Today")
        assertThat(page(ThreadsKey).left).isGreaterThan(0.dp)
        assertThat(page(TodayKey).left).isLessThan(0.dp)
        assertThat(settings()).isEqualTo(corner)
        finishChange()
        rule.onNodeWithContentDescription("Settings").performClick()
        assertThat(settingsOpened).isEqualTo(1)
    }

    @Test
    fun `a change can be reversed or overtaken while it runs`() {
        launch()
        startChange("Threads")
        val halfway = page(TodayKey).left
        startChange("Today")
        // It turns around where it is instead of starting over.
        assertThat(page(TodayKey).left).isIn(Range.open(halfway - 200.dp, 0.dp))
        listOf("Threads", "Memory", "Threads", "Today", "Memory").forEach(::startChange)
        finishChange()
        rule.onNodeWithText("Memory").assertIsSelected()
        assertThat(page(MemoryKey).left).isEqualTo(0.dp)
        listOf(TodayKey, ThreadsKey).forEach { rule.onNodeWithTag("page $it").assertDoesNotExist() }
    }

    @Test
    fun `a tab keeps its place, and Back leads to Today first`() {
        launch()
        rule.onNodeWithText("Threads").performClick()
        rule.onNodeWithText("$ThreadsKey line 30").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Memory").performClick()
        rule.onNodeWithText("$MemoryKey line 0").assertIsDisplayed()
        rule.onNodeWithText("Threads").performClick()
        rule.onNodeWithText("$ThreadsKey line 30").assertIsDisplayed()

        val back = rule.activity.onBackPressedDispatcher
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Today").assertIsSelected()
        // Nothing left to go back to: the system leaves the app.
        rule.runOnUiThread { assertThat(back.hasEnabledCallbacks()).isFalse() }
    }
}
