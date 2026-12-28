package io.github.mirageyep.personalagent.feature.chat

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.testing.testReminder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the everyday cards and the web search card let the user do (PLAN §9.3.15). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class EverydayCardsTest {
    @get:Rule
    val rule = createComposeRule()

    private val cancelled = mutableListOf<String>()
    private val openedNotes = mutableListOf<String>()
    private val openedLinks = mutableListOf<String>()
    private val decisions = mutableListOf<Pair<String, ApprovalDecision>>()
    private var allowed = 0

    private fun show(state: ChatUiState) = rule.setContent {
        val links =
            object : UriHandler {
                override fun openUri(uri: String) {
                    openedLinks += uri
                }
            }
        CupcakeTheme(reduceMotion = true) {
            CompositionLocalProvider(LocalUriHandler provides links) {
                ChatScreen(
                    state,
                    ChatActions(
                        onDecide = { id, d -> decisions += id to d },
                        onCancelReminder = { cancelled += it },
                        onAllowNotifications = { allowed++ },
                        onOpenNote = { openedNotes += it }
                    )
                )
            }
        }
    }

    private fun tool(
        id: String,
        name: String,
        target: String,
        state: ToolState = ToolState.DONE,
        itemId: String? = null,
        preview: ToolPreview? = null,
        askReason: AskReason? = null,
        outcome: String = "saved"
    ) = ReplyBlock.Tool(
        ToolUi(
            id,
            name,
            ToolCatalog.kind(name)!!,
            target,
            state,
            if (state == ToolState.DONE) ToolRunStatus.OK else null,
            preview = preview,
            outcome = if (state == ToolState.DONE) outcome else null,
            itemId = itemId,
            dueAt = if (name == EverydayTools.CREATE_REMINDER) 1_766_131_200_000 else null,
            askReason = askReason
        )
    )

    private fun chat(
        blocks: List<ReplyBlock>,
        reminders: Map<String, Reminder> = emptyMap(),
        notificationsOn: Boolean = true,
        generating: Boolean = false
    ) = ChatUiState(
        loading = false,
        title = "T",
        modelName = "Claude Sonnet 5.5",
        generating = generating,
        reminders = reminders,
        notificationsOn = notificationsOn,
        messages =
            listOf(
                ChatMessageUi("q", fromUser = true, text = "Go"),
                ChatMessageUi(
                    "a",
                    fromUser = false,
                    text = "",
                    status = if (generating) MessageStatus.STREAMING else MessageStatus.COMPLETE,
                    blocks = blocks
                )
            )
    )

    @Test
    fun `a pending reminder can be cancelled, and notifications allowed`() {
        show(
            chat(
                listOf(tool("c1", EverydayTools.CREATE_REMINDER, "Stretch", itemId = "r1")),
                reminders = mapOf("r1" to testReminder()),
                notificationsOn = false
            )
        )
        rule.onNodeWithText("Cancel reminder").performClick()
        rule.onNodeWithText("Allow notifications").performClick()
        assertThat(cancelled).containsExactly("r1")
        assertThat(allowed).isEqualTo(1)
    }

    @Test
    fun `a reminder's card shows how it repeats and when it comes next, as it is now`() {
        val nextWeek = testReminder(dueAt = 1_766_131_200_000 + 6 * 86_400_000L, repeat = "weekly 4 08:00")
        show(
            chat(
                listOf(tool("c1", EverydayTools.CREATE_REMINDER, "Stretch", itemId = "r1", outcome = "set")),
                reminders = mapOf("r1" to nextWeek)
            )
        )
        rule.onNodeWithText("Set reminder · Every week").assertExists()
        // It was set for a Friday and is on Thursdays now.
        rule.onNodeWithText("Thu 8:00\u202fAM").assertExists()
    }

    @Test
    fun `the question before a reminder says how it will repeat`() {
        val change =
            ToolPreview.ReminderChange(
                "Stretch",
                1_766_131_200_000,
                "UTC",
                emptySet(),
                Recurrence.parse("weekly 12345 08:00")
            )
        show(
            chat(
                listOf(
                    tool("c1", EverydayTools.CREATE_REMINDER, "Stretch", state = ToolState.WAITING, preview = change)
                ),
                generating = true
            )
        )
        rule.onNodeWithText(" · Monday to Friday", substring = true).assertExists()
    }

    @Test
    fun `a cancelled reminder offers nothing, and a saved note opens`() {
        show(
            chat(
                listOf(
                    tool("c1", EverydayTools.CREATE_REMINDER, "Stretch", itemId = "r1"),
                    tool("c2", EverydayTools.SAVE_NOTE, "Packing list", itemId = "n1")
                ),
                reminders = mapOf("r1" to testReminder().copy(status = ReminderStatus.CANCELLED)),
                notificationsOn = false
            )
        )
        rule.onAllNodesWithText("Cancel reminder").assertCountEquals(0)
        rule.onAllNodesWithText("Allow notifications").assertCountEquals(0)
        rule.onNodeWithText("Open note").performClick()
        assertThat(openedNotes).containsExactly("n1")
    }

    @Test
    fun `a call asked for a reason is allowed once, with nothing to tick`() {
        val note = ToolPreview.NoteChange("Summary", "Three points", null, false, emptySet())
        show(
            chat(
                listOf(
                    tool("c1", EverydayTools.WEB_FETCH, "https://example.com/a"),
                    tool(
                        "c2",
                        EverydayTools.SAVE_NOTE,
                        "Summary",
                        ToolState.WAITING,
                        preview = note,
                        askReason = AskReason.WEB_CONTENT
                    )
                ),
                generating = true
            )
        )
        rule.onNodeWithText("Asked because this chat contains text from the web.").assertIsDisplayed()
        rule.onAllNodesWithText("Don't ask again", substring = true).assertCountEquals(0)
        rule.onNodeWithText("Allow").performClick()
        assertThat(decisions).containsExactly("c2" to ApprovalDecision.ALLOW_ONCE)
    }

    @Test
    fun `the search card opens to its sources, and they open in the browser`() {
        show(
            chat(
                listOf(
                    ReplyBlock.WebSearch(
                        "s",
                        listOf("weather Berlin today"),
                        listOf(
                            WebSource("https://weather.example/berlin", "Berlin weather"),
                            WebSource("https://news.example/today", "Berlin today")
                        ),
                        running = false
                    ),
                    ReplyBlock.Text("t", "Sunny.")
                )
            )
        )
        rule.onAllNodesWithText("Berlin weather").assertCountEquals(0)
        rule.onNodeWithText("Searched the web").performClick()
        rule.onNodeWithText("Berlin weather").assertIsDisplayed().performClick()
        assertThat(openedLinks).containsExactly("https://weather.example/berlin")
    }
}
