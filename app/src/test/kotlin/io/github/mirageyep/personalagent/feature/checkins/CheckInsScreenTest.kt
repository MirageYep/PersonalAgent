package io.github.mirageyep.personalagent.feature.checkins

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.schedule.QuietHours
import io.github.mirageyep.personalagent.testing.testTask
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class CheckInsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(CheckInsState(loading = false))
    private val log = mutableListOf<String>()

    private fun show() = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            CheckInsScreen(
                state,
                CheckInsActions(
                    onCheckIn = { state = state.copy(checkIn = it) },
                    onCheckInTime = { log += "check-in $it" },
                    onReflection = { log += "reflection" },
                    onQuiet = { log += "quiet ${it.from} ${it.to}" },
                    onAllowNotifications = { log += "allow" }
                )
            )
        }
    }

    private fun count(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    /** Opens the clock of a row and keeps its time. */
    private fun keepTime(row: String) {
        rule.onNodeWithText(row).performScrollTo().performClick()
        rule.onNodeWithText("OK").performClick()
    }

    @Test
    fun `the check-in has a time once it is on, and says when quiet hours or Android hold it back`() {
        show()
        assertThat(count("Time")).isEqualTo(0)
        rule.onNodeWithText("Daily check-in").assertIsOff().performClick()
        rule.onNodeWithText("Daily check-in").assertIsOn()
        rule.onNodeWithText("Time").assertTextContains("8:00", substring = true)
        assertThat(count("within your quiet hours") + count("Notifications are off")).isEqualTo(0)
        keepTime("Time")

        rule.runOnIdle { state = state.copy(checkInAt = LocalTime.of(6, 59), notificationsOn = false) }
        assertThat(count("within your quiet hours")).isEqualTo(1)
        rule.onNodeWithText("Notifications are off for Cupcake").performClick()
        assertThat(log).containsExactly("check-in 20:00", "allow").inOrder()

        rule.runOnIdle { state = state.copy(checkIn = false) }
        assertThat(count("within your quiet hours") + count("Notifications are off")).isEqualTo(0)
    }

    @Test
    fun `quiet hours have a start and an end`() {
        rule.runOnIdle { state = state.copy(quiet = QuietHours(LocalTime.of(23, 0), LocalTime.of(6, 30))) }
        show()
        rule.onNodeWithText("From").assertTextContains("11:00", substring = true)
        rule.onNodeWithText("To").assertTextContains("6:30", substring = true)
        keepTime("From")
        keepTime("To")
        assertThat(log).containsExactly("quiet 23:00 06:30", "quiet 23:00 06:30")
    }

    @Test
    fun `the weekly reflection is explained until there is one, then its schedule shows`() {
        show()
        val row = rule.onNodeWithText("Weekly reflection")
        row.assertTextContains("It asks the model once a week.", substring = true).performClick()
        assertThat(log).containsExactly("reflection")

        val task = testTask().copy(schedule = "weekly 7 18:00")
        rule.runOnIdle { state = state.copy(reflection = task) }
        row.assertTextContains("Sunday at 6:00", substring = true)
        rule.runOnIdle { state = state.copy(reflection = task.copy(enabled = false)) }
        row.assertTextContains("· Paused", substring = true)
        rule.runOnIdle { state = state.copy(reflection = task.copy(schedule = "hourly 5")) }
        row.assertTextContains("Paused")
    }
}
