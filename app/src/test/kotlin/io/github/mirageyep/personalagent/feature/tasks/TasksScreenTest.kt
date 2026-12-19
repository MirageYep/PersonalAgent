package io.github.mirageyep.personalagent.feature.tasks

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Tasks page's reminders and the chats that wait for the user (PLAN §9.3.12). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class TasksScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val cancelled = mutableListOf<String>()
    private val dismissed = mutableListOf<String>()
    private var allowed = 0

    private fun show(state: TasksUiState) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            TasksScreen(
                state,
                { opened += it },
                onCancelReminder = { cancelled += it },
                onDismissReminder = { dismissed += it },
                onAllowNotifications = { allowed++ }
            )
        }
    }

    @Test
    fun `reminders are cancelled or dismissed, and open their chat`() {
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
        rule.onNodeWithText("Notifications are off, so reminders cannot pop up.").assertIsDisplayed()
        rule.onNodeWithText("Allow notifications").performClick()
        rule.onNodeWithContentDescription("Cancel reminder").performClick()
        rule.onNodeWithText("Missed").assertIsDisplayed()
        rule.onNodeWithText("Dismiss").performClick()
        rule.onNodeWithText("Call Mom").performClick()
        assertThat(allowed).isEqualTo(1)
        assertThat(cancelled).containsExactly("r1")
        assertThat(dismissed).containsExactly("r2")
        assertThat(opened).containsExactly("c1")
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
