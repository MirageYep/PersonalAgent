package io.github.mirageyep.personalagent.feature.threads

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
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
            onSearch = { log += "search $it" },
            onShowArchived = { log += "archived $it" },
            onRename = { id, title -> log += "rename $id $title" },
            onPin = { id, pinned -> log += "pin $id $pinned" },
            onArchive = { id, archive -> log += "archive $id $archive" },
            onExport = { log += "export ${it.id}" },
            onDelete = { log += "delete $it" }
        )
    private val run = ThreadRowUi("1", "Long run", "21:40", "Sunday it is")
    private var state by
        mutableStateOf(
            ThreadsUiState(groups = listOf(ThreadGroup.TODAY to listOf(run, ThreadRowUi("2", "Gifts", "Dec 9"))))
        )

    private fun launch() = rule.setContent { CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions) } }

    @Test
    fun `rows open, long press archives or deletes, and Settings is in the corner`() {
        var settings = 0
        rule.setContent {
            CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions, onOpenSettings = { settings++ }) }
        }
        rule.onNodeWithText("Sunday it is").performClick()
        rule.onNodeWithText("Long run").performTouchInput { longClick() }
        rule.onNodeWithText("Archive").performClick()
        rule.onNodeWithText("Gifts").performTouchInput { longClick() }
        rule.onNodeWithText("Delete").performClick()
        assertThat(log).containsExactly("open 1 null", "archive 1 true", "delete 2").inOrder()
        rule.onNodeWithText("Settings").performClick()
        assertThat(settings).isEqualTo(1)
    }

    // "Rename" is not covered here: any text field in an AlertDialog is measured forever under Robolectric.
    @Test
    fun `long press offers pin and export`() {
        launch()
        fun menu(item: String) {
            rule.onNodeWithText("Long run").performTouchInput { longClick() }
            rule.onNodeWithText(item).performClick()
        }
        menu("Pin")
        menu("Export as Markdown")
        assertThat(log).containsExactly("pin 1 true", "export 1").inOrder()
    }

    @Test
    fun `search shows threads and messages and opens the message`() {
        launch()
        rule.onNodeWithText("Search threads and messages").performTextInput("sun")
        rule.waitForIdle()
        assertThat(log).containsExactly("search sun")
        log.clear()
        state =
            state.copy(
                query = "sun",
                foundThreads = listOf(ThreadRowUi("3", "Sunny days", "Dec 1")),
                foundMessages = listOf(HitUi("1", "m7", "Long run", Snippets.around("On Sunday", "sun"), "21:40"))
            )
        rule.onNodeWithText("Sunny days").assertIsDisplayed()
        rule.onNodeWithText("On Sunday").performClick()
        assertThat(log).containsExactly("open 1 m7")
        state = state.copy(foundThreads = emptyList(), foundMessages = emptyList())
        rule.onNodeWithText("Nothing found").assertIsDisplayed()
        rule.onNodeWithContentDescription("Clear search").performClick()
        assertThat(log.last()).isEqualTo("search ")
    }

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
    fun `the journal is always first, with a short menu`() {
        val actions = ThreadsActions(onOpenJournal = { log += "journal" }, onDelete = { log += "delete $it" })
        state = ThreadsUiState(journal = JournalRowUi("Journal"))
        rule.setContent { CupcakeTheme(reduceMotion = true) { ThreadsScreen(state, actions) } }
        // Its chat was deleted; a tap makes a new one.
        rule.onNodeWithText("Journal").performTouchInput { longClick() }
        rule.onNodeWithText("Delete").assertDoesNotExist()
        rule.onNodeWithText("Journal").performClick()

        state = ThreadsUiState(journal = JournalRowUi("Journal", ThreadRowUi("j", "Journal", "21:40", "A good day")))
        rule.onNodeWithText("A good day").performTouchInput { longClick() }
        rule.onNodeWithText("Rename").assertIsDisplayed()
        rule.onNodeWithText("Export as Markdown").assertIsDisplayed()
        rule.onNodeWithText("Pin").assertDoesNotExist()
        rule.onNodeWithText("Archive").assertDoesNotExist()
        rule.onNodeWithText("Delete").performClick()
        assertThat(log.filterNot { it == "journal" }).containsExactly("delete j")
        assertThat(log).contains("journal")

        state = state.copy(archived = true)
        rule.onNodeWithText("Journal").assertDoesNotExist()
    }
}
