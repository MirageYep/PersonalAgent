package io.github.mirageyep.personalagent.feature.threads

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.threads.Snippets
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ThreadsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val log = mutableListOf<String>()
    private val actions =
        ThreadsActions(
            onOpen = { id, message -> log += "open $id $message" },
            onOpenNote = { log += "note $it" },
            onSearch = { log += "search $it" },
            onShowArchived = { log += "archived $it" },
            onManage = { log += "manage $it" },
            onRename = { id, title -> log += "rename $id $title" },
            onPin = { id, pinned -> log += "pin $id $pinned" },
            onArchive = { id, archive -> log += "archive $id $archive" },
            onExport = { id, title -> log += "export $id $title" },
            onDelete = { log += "delete $it" }
        )
    private val run = ThreadRowUi("1", "Long run", "21:40", "Sunday it is")
    private var state by
        mutableStateOf(
            ThreadsUiState(groups = listOf(ThreadGroup.TODAY to listOf(run, ThreadRowUi("2", "Gifts", "Dec 9"))))
        )

    private fun launch() = rule.setContent { CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions) } }

    @Test
    fun `a tap opens a chat, a long press asks for its details, and Settings is right of Archive`() {
        var settings = 0
        rule.setContent {
            CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions, onOpenSettings = { settings++ }) }
        }
        rule.onNodeWithText("Sunday it is").performClick()
        rule.onNodeWithText("Gifts").performTouchInput { longClick() }
        assertThat(log).containsExactly("open 1 null", "manage 2").inOrder()
        val archive = rule.onNodeWithContentDescription("Show archived threads").getUnclippedBoundsInRoot()
        val gear = rule.onNodeWithContentDescription("Settings").performClick().getUnclippedBoundsInRoot()
        assertThat(settings).isEqualTo(1)
        assertThat(gear.top).isEqualTo(archive.top)
        // Two neighbors: only what widens their touch targets is between them.
        assertThat((gear.left - archive.right).value).isWithin(1f).of(8f)
    }

    /** The only way out of the archive beside other pages, where Android's gesture is for those. */
    @Test
    fun `the button of the archive leads there and back`() {
        launch()
        val button = rule.onNodeWithContentDescription("Show archived threads")
        button.assertIsOff().performClick()
        state = state.copy(archived = true)
        button.assertIsOn().performClick()
        assertThat(log).containsExactly("archived true", "archived false").inOrder()
    }

    @Test
    fun `beside other pages the list has a button for a new chat`() {
        var started = 0
        rule.setContent {
            CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions, onNewChat = { started++ }) }
        }
        rule.onNodeWithContentDescription("New chat").performClick()
        assertThat(started).isEqualTo(1)
    }

    @Test
    fun `a list at its top shows what comes above, and one that was scrolled stays where it is`() {
        val many = List(40) { ThreadRowUi("r$it", "Row $it", "Dec 1") }
        state = ThreadsUiState(groups = listOf(ThreadGroup.OLDER to many))
        launch()
        state = ThreadsUiState(groups = listOf(ThreadGroup.TODAY to listOf(run), ThreadGroup.OLDER to many))
        rule.onNodeWithText("Long run").assertIsDisplayed()

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        rule.onNodeWithText("Row 19").assertIsDisplayed()
        state =
            state.copy(groups = listOf(ThreadGroup.PINNED to listOf(ThreadRowUi("p", "Pin", "Dec 1"))) + state.groups)
        rule.onNodeWithText("Row 19").assertIsDisplayed()
        rule.onNodeWithText("Pin").assertDoesNotExist()
    }

    private val details =
        ThreadDetailsUi(
            "1",
            "Long run",
            created = "Dec 1, 2026, 9:00 AM",
            lastMessage = "Dec 28, 2026, 9:40 PM",
            model = "Claude Opus 5.6",
            effort = "xhigh",
            persona = "Coach"
        )

    // "Rename" is not covered here: any text field in an AlertDialog is measured forever under Robolectric.
    @Test
    fun `the details say what the chat is, and each action is done and closes them`() {
        launch()
        fun choose(item: String, shown: ThreadDetailsUi = details) {
            state = state.copy(details = shown)
            rule.onNodeWithText(item).performScrollTo().performClick()
            rule.waitForIdle()
            assertThat(log.last()).isEqualTo("manage null")
            state = state.copy(details = null)
            rule.waitForIdle()
        }
        state = state.copy(details = details)
        for (text in listOf("Dec 1, 2026, 9:00 AM", "Dec 28, 2026, 9:40 PM", "Claude Opus 5.6", "xhigh", "Coach")) {
            rule.onNodeWithText(text, substring = true).assertIsDisplayed()
        }
        rule.onNodeWithText("Incognito", substring = true).assertDoesNotExist()
        choose("Pin")
        choose("Archive")
        choose("Export as Markdown")
        choose("Delete")
        choose("Unpin", details.copy(pinned = true))
        choose("Move to Threads", details.copy(archived = true))
        assertThat(log.filterNot { it == "manage null" }).containsExactly(
            "pin 1 true",
            "archive 1 true",
            "export 1 Long run",
            "delete 1",
            "pin 1 false",
            "archive 1 false"
        ).inOrder()
        state = state.copy(details = details.copy(model = null, effort = null, incognito = true))
        rule.onNodeWithText("Model").assertDoesNotExist()
        rule.onNodeWithText("Incognito", substring = true).assertIsDisplayed()
    }

    @Test
    fun `screen readers archive and delete without the details`() {
        launch()
        fun act(label: String) {
            val actions =
                rule.onNode(hasText("Long run") and hasClickAction()).fetchSemanticsNode()
                    .config[SemanticsActions.CustomActions]
            rule.runOnUiThread { actions.single { it.label == label }.action() }
        }
        act("Archive")
        act("Delete")
        assertThat(log).containsExactly("archive 1 true", "delete 1").inOrder()
    }

    @Test
    fun `search shows threads, notes and messages and opens them`() {
        launch()
        rule.onNodeWithText("Search threads, messages and notes").performTextInput("sun")
        rule.waitForIdle()
        assertThat(log).containsExactly("search sun")
        log.clear()
        state =
            state.copy(
                query = "sun",
                found =
                    FoundUi(
                        "sun",
                        threads = listOf(ThreadRowUi("3", "Sunny days", "Dec 1", marks = listOf(0..2))),
                        notes = listOf(NoteHitUi("n1", "Garden", emptyList(), around("Needs sun"), "Dec 2")),
                        messages = listOf(HitUi("1", "m7", "Long run", around("On Sunday"), "21:40")),
                        more = true
                    )
            )
        rule.onNodeWithContentDescription("3 results").assertExists()
        rule.onNodeWithText("Only the newest 100 messages are shown.").assertIsDisplayed()
        rule.onNodeWithText("Needs sun").performClick()
        assertThat(log).containsExactly("note n1")
        log.clear()
        rule.onNodeWithText("Sunny days").performTouchInput { longClick() }
        rule.onNodeWithText("On Sunday").performTouchInput { longClick() }
        assertThat(log).containsExactly("manage 3", "manage 1").inOrder()
        log.clear()
        rule.onNodeWithText("On Sunday").performClick()
        assertThat(log).containsExactly("open 1 m7")
        state = state.copy(query = "sunny", found = FoundUi("sun"))
        rule.onNodeWithText("Nothing found").assertIsDisplayed()
        // The text belongs to the search that has finished.
        rule.onNodeWithText("No thread, message or note contains “sun”.").assertIsDisplayed()
        state = state.copy(found = FoundUi("sun moon", severalWords = true))
        rule.onNodeWithText("has all of these words", substring = true).assertIsDisplayed()
        state = state.copy(found = FoundUi("上海天气", tip = true))
        rule.onNodeWithText("Put a space between words", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Clear search").performClick()
        assertThat(log.last()).isEqualTo("search ")
    }

    @Test
    fun `Back ends a search only while the page is open`() {
        var open by mutableStateOf(false)
        var left = 0
        lateinit var back: OnBackPressedDispatcher
        state = state.copy(query = "sun")
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            BackHandler { left++ }
            CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions, handlesBack = open) }
        }
        rule.runOnIdle { back.onBackPressed() }
        assertThat(left to log.size).isEqualTo(1 to 0)
        open = true
        rule.runOnIdle { back.onBackPressed() }
        assertThat(left).isEqualTo(1)
        assertThat(log).containsExactly("search ")
    }

    private fun around(text: String) = Snippets.around(text, SearchQuery.of("sun")!!)

    @Test
    fun `the archive has its own empty state`() {
        state = ThreadsUiState()
        launch()
        rule.onNodeWithText("No conversations yet").assertIsDisplayed()
        rule.onNodeWithContentDescription("Show archived threads").performClick()
        assertThat(log).containsExactly("archived true")
        state = ThreadsUiState(archived = true)
        rule.onNodeWithText("Nothing archived").assertIsDisplayed()
    }

    @Test
    fun `the journal is always first, and is neither pinned nor archived`() {
        val actions = ThreadsActions(onOpenJournal = { log += "journal" }, onManage = { log += "manage $it" })
        state = ThreadsUiState(journal = JournalRowUi("Journal"))
        rule.setContent { CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions) } }
        // Its chat was deleted: there is nothing to manage, and a tap makes a new one.
        rule.onNodeWithText("Journal").performTouchInput { longClick() }
        rule.onNodeWithText("Journal").performClick()
        assertThat(log.filterNot { it == "journal" }).isEmpty()
        assertThat(log).contains("journal")

        log.clear()
        state = ThreadsUiState(journal = JournalRowUi("Journal", ThreadRowUi("j", "Journal", "21:40", "A good day")))
        rule.onNodeWithText("A good day").performTouchInput { longClick() }
        assertThat(log).containsExactly("manage j")
        state = state.copy(details = ThreadDetailsUi("j", "Journal", "Dec 1, 2026, 9:00 AM", journal = true))
        rule.onNodeWithText("Rename").assertIsDisplayed()
        rule.onNodeWithText("Export as Markdown").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertExists()
        rule.onNodeWithText("Pin").assertDoesNotExist()
        rule.onNodeWithText("Archive").assertDoesNotExist()

        state = state.copy(archived = true, details = null)
        rule.onNodeWithText("Journal").assertDoesNotExist()
    }
}
