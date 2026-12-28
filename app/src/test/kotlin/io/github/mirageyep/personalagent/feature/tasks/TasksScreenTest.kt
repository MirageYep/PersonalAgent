package io.github.mirageyep.personalagent.feature.tasks

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Scheduled tasks, reminders and the chats that wait for the user (PLAN §9.3.12, §9.5.2). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class TasksScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val done = mutableListOf<String>()

    private fun show(state: TasksUiState) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            TasksScreen(
                state,
                TasksActions(
                    onOpenChat = { id, _ -> opened += id },
                    onEditTask = { done += "edit $it" },
                    onRunTask = { done += "run $it" },
                    onTaskOn = { id, on -> done += "$id on: $on" },
                    onDeleteTask = { done += "delete $it" },
                    onCancelReminder = { done += "cancel $it" },
                    onDismissReminder = { done += "dismiss $it" },
                    onAllowNotifications = { done += "allow" }
                )
            )
        }
    }

    private fun choose(label: String, task: String) {
        rule.onNodeWithContentDescription("More options for $task").performClick()
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
    }

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `reminders are cancelled or dismissed, and a tap changes them`() {
        show(
            TasksUiState(
                loading = false,
                reminders =
                    listOf(
                        ReminderRowUi(
                            "r1",
                            "Call Mom",
                            4_102_444_800_000,
                            "UTC",
                            missed = false,
                            conversationId = "c1"
                        ),
                        ReminderRowUi("r2", "Cake", 1_766_131_200_000, "UTC", missed = true, conversationId = null)
                    ),
                notificationsOn = false
            )
        )
        rule.onNodeWithText("Notifications are off, so reminders and results cannot pop up.").assertIsDisplayed()
        rule.onNodeWithText("Allow notifications").performClick()
        rule.onNodeWithContentDescription("Cancel reminder").performClick()
        rule.onNodeWithText("Missed").assertIsDisplayed()
        rule.onNodeWithText("Dismiss").performClick()
        assertThat(done).containsExactly("allow", "cancel r1", "dismiss r2").inOrder()
        rule.onNodeWithText("Call Mom").performClick()
        rule.onNodeWithText("Edit reminder").assertIsDisplayed()
        rule.onNodeWithText("Open chat").performScrollTo().performClick()
        rule.waitForIdle()
        assertThat(opened).containsExactly("c1")
        assertThat(count("Edit reminder")).isEqualTo(0)
    }

    @Test
    fun `a task is edited with a tap, and its menu offers what is possible now`() {
        val news = ScheduledUi("t1", "News", Recurrence.parse("weekly 1234567 07:30"), next = 0, zoneId = "UTC")
        show(
            TasksUiState(
                loading = false,
                scheduled =
                    listOf(
                        news.copy(chatId = "c1", problem = TaskResult.FAILED),
                        news.copy("t2", "Week", Recurrence.parse("weekly 7 18:00"), paused = true, next = null),
                        news.copy("t3", "Plan", Recurrence.parse("monthly 31 20:00"), running = true),
                        news.copy(id = "t4", name = "Later", recurrence = null, paused = true, next = null)
                    )
            )
        )
        rule.onNodeWithText("Every day at 7:30", substring = true).assertTextContains("Next: ", substring = true)
        rule.onNodeWithText("Last run failed").assertIsDisplayed()
        rule.onNodeWithText("Sunday at 6:00", substring = true).assertTextContains("Paused", substring = true)
        rule.onNodeWithText("On day 31 of the month at 8:00", substring = true)
            .assertTextContains("Running", substring = true)
        rule.onNodeWithText("Later").assertTextContains("Paused")
        rule.onNodeWithText("News").performClick()
        choose("Run now", "News")
        choose("Pause", "News")
        choose("Open last chat", "News")
        choose("Resume", "Week")
        assertThat(done).containsExactly("edit t1", "run t1", "t1 on: false", "t2 on: true").inOrder()
        assertThat(opened).containsExactly("c1")
        // One that runs cannot be started again, and one without a chat has none to open.
        rule.onNodeWithContentDescription("More options for Plan").performClick()
        assertThat(count("Run now")).isEqualTo(0)
        assertThat(count("Open last chat")).isEqualTo(0)
        rule.onNodeWithText("Pause").performClick()
        // A schedule that this version cannot read is set anew in the editor.
        rule.onNodeWithContentDescription("More options for Later").performClick()
        assertThat(count("Resume")).isEqualTo(0)
    }

    @Test
    fun `a task is deleted only after a question`() {
        val task = ScheduledUi("t1", "News", Recurrence.parse("monthly 31 07:30"), next = 0, zoneId = "UTC")
        show(TasksUiState(loading = false, scheduled = listOf(task)))
        choose("Delete", "News")
        rule.onNodeWithText("Delete News?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertThat(done).isEmpty()
        choose("Delete", "News")
        rule.onNodeWithText("Delete").performClick()
        assertThat(done).containsExactly("delete t1")
    }

    @Test
    fun `the plus adds a task or a reminder`() {
        show(TasksUiState(loading = false))
        rule.onNodeWithContentDescription("Add").performClick()
        // The empty page has a button with the same words.
        rule.onNodeWithText("New reminder").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Remind me of").assertExists()
        assertThat(done).isEmpty()
    }

    @Test
    fun `the sheet stays open when the phone is turned, and when the reminder comes meanwhile`() {
        val reminder = ReminderRowUi("r1", "Call Mom", 4_102_444_800_000, "UTC", missed = false, conversationId = null)
        var state by mutableStateOf(TasksUiState(loading = false, reminders = listOf(reminder)))
        val saved = mutableListOf<String>()
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CupcakeTheme(reduceMotion = true) {
                TasksScreen(state, TasksActions(onSaveReminder = { id, text, _, _ -> saved += "$id $text" }))
            }
        }
        rule.onNodeWithText("Call Mom").performClick()
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Edit reminder").assertIsDisplayed()
        rule.runOnIdle { state = state.copy(reminders = emptyList()) }
        rule.onNode(hasSetTextAction()).performTextInput(" at noon")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        rule.waitForIdle()
        assertThat(saved).containsExactly("r1 Call Mom at noon")
        assertThat(count("Edit reminder")).isEqualTo(0)
    }

    @Test
    fun `an empty page starts with a task`() {
        show(TasksUiState(loading = false))
        rule.onNodeWithText("New task").performClick()
        assertThat(done).containsExactly("edit null")
    }

    @Test
    fun `a chat outside Terminal mode shows the tool it waits for`() {
        show(
            TasksUiState(
                loading = false,
                tasks =
                    listOf(
                        TaskUi(
                            "c2",
                            "Read the article",
                            "~/cupcake",
                            TaskState.WAITING,
                            steps = 1,
                            recent = emptyList(),
                            activeAt = 0,
                            terminal = false,
                            activeTool = EverydayTools.WEB_FETCH
                        )
                    )
            )
        )
        rule.onNodeWithText("Waiting: Read web page", substring = true).assertIsDisplayed()
        assertThat(rule.onAllNodesWithText("~/cupcake", substring = true).fetchSemanticsNodes()).isEmpty()
        // Without reminders there are no section headers.
        assertThat(rule.onAllNodesWithText("Chats", ignoreCase = true).fetchSemanticsNodes()).isEmpty()
        rule.onNodeWithText("Read the article").performClick()
        assertThat(opened).containsExactly("c2")
    }

    @Test
    fun `with nothing to show, the page says what will appear`() {
        show(TasksUiState(loading = false))
        rule.onNodeWithText("Nothing here yet").assertIsDisplayed()
    }
}
