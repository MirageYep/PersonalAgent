package io.github.mirageyep.personalagent.feature.checkins

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.testing.testTask
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class CheckInsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(CheckInsState(loading = false))
    private var opened = 0

    private fun show() = rule.setContent {
        CupcakeTheme(reduceMotion = true) { CheckInsScreen(state, onBack = {}, onReflection = { opened++ }) }
    }

    @Test
    fun `the weekly reflection is explained until there is one, then its schedule shows`() {
        show()
        val row = rule.onNodeWithText("Weekly reflection")
        row.assertTextContains("It asks the model once a week.", substring = true).performClick()
        assertThat(opened).isEqualTo(1)

        val task = testTask().copy(schedule = "weekly 7 18:00")
        rule.runOnIdle { state = state.copy(reflection = task) }
        row.assertTextContains("Sunday at 6:00", substring = true)
        rule.runOnIdle { state = state.copy(reflection = task.copy(enabled = false)) }
        row.assertTextContains("· Paused", substring = true)
        rule.runOnIdle { state = state.copy(reflection = task.copy(schedule = "hourly 5")) }
        row.assertTextContains("Paused")
    }
}
