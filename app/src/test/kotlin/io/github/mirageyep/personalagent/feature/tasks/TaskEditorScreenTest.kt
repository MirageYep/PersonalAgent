package io.github.mirageyep.personalagent.feature.tasks

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import io.github.mirageyep.personalagent.domain.schedule.TaskCost
import io.github.mirageyep.personalagent.testing.testTask
import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class TaskEditorScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(TaskEditorState(loading = false, isNew = false, draft = testTask()))
    private var saved = 0
    private var closed = 0

    private fun show() = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            TaskEditorScreen(
                state,
                TaskEditorActions(
                    onSchedule = { state = state.copy(schedule = it, changed = true) },
                    onWithWeek = {
                        state = state.copy(draft = state.draft?.copy(withWeek = it), reach = TaskReach.WEEK)
                    },
                    onSave = { saved++ },
                    onClose = { closed++ }
                )
            )
        }
    }

    private fun exists(text: String) =
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `days are chosen one by one, and at least one is needed`() {
        state = state.copy(schedule = ScheduleDraft(Repeat.WEEKLY, setOf(DayOfWeek.TUESDAY), time = LocalTime.of(7, 0)))
        show()
        rule.onNodeWithText("Chosen days").assertIsDisplayed()
        rule.onNodeWithText("Tue").performScrollTo().assertIsSelected().performClick()
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Fri").performScrollTo().performClick()
        rule.onNodeWithText("Sun").performScrollTo().performClick()
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        assertThat(saved).isEqualTo(1)
        assertThat(state.schedule.days).containsExactly(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY)
    }

    @Test
    fun `leaving asks only when something would be lost`() {
        show()
        // Nothing to ask about: Android's back gesture is left to the navigation.
        rule.runOnIdle { assertThat(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()).isFalse() }
        rule.runOnIdle { state = state.copy(changed = true) }
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("This task has changes that are not saved.").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertThat(closed).isEqualTo(0)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Discard").performClick()
        assertThat(closed).isEqualTo(1)
    }

    @Test
    fun `it says what a run may do and roughly costs`() {
        show()
        assertThat(exists("so it only reads")).isTrue()
        assertThat(exists("a run with this model")).isFalse()
        rule.runOnIdle {
            state =
                state.copy(
                    draft = testTask().copy(run = TaskRun(lastCostUsd = 0.0213)),
                    cost = TaskCost(0.011, 0.1149, 3.5619),
                    reach = TaskReach.NO_SEARCH
                )
        }
        val cost = "Roughly \$0.011 to \$0.11 a run with this model, at most about \$3.60 a month."
        rule.onNodeWithText("$cost The last run cost \$0.0213.").assertExists()
        assertThat(exists("cannot search the web")).isTrue()
        rule.runOnIdle { state = state.copy(cost = TaskCost(0.0, 0.0, 0.0), reach = TaskReach.NO_TOOLS) }
        rule.onNodeWithText("The last run cost \$0.0213.").assertExists()
        assertThat(exists("cannot use tools")).isTrue()
        rule.runOnIdle { state = state.copy(draft = testTask(), cost = null, costUnknown = true) }
        rule.onNodeWithText("The price of this model is not known", substring = true).assertExists()
    }

    @Test
    fun `the week can go along, and then nothing promises the web`() {
        show()
        assertThat(exists("It can search the web and your notes")).isTrue()
        rule.onNodeWithText("Add my week").performScrollTo().assertIsOff().performClick()
        rule.onNodeWithText("Add my week").assertIsOn()
        assertThat(exists("It can search the web")).isFalse()
        assertThat(exists("It can search your notes")).isTrue()
    }

    @Test
    fun `without room, or without exact alarms, it says so`() {
        state = state.copy(isNew = true, full = true, exactAlarms = false)
        show()
        rule.onNodeWithText("You can have 20 tasks. Delete one to add another.").assertIsDisplayed()
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Android does not let Cupcake set exact alarms", substring = true).assertExists()
        rule.runOnIdle { state = state.copy(isNew = false, exactAlarms = true) }
        assertThat(exists("You can have 20 tasks")).isFalse()
        assertThat(exists("exact alarms")).isFalse()
        rule.onNodeWithText("Save").assertIsEnabled()
    }
}
