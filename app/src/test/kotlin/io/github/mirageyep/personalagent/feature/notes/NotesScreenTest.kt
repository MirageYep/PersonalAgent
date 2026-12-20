package io.github.mirageyep.personalagent.feature.notes

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.Note
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Notes page and the editor's content; the sheet around it has no test of its own (DEC-009). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class NotesScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val searches = mutableListOf<String>()
    private val saved = mutableListOf<Pair<String, String>>()
    private val deleted = mutableListOf<String>()
    private val chats = mutableListOf<String>()

    private val note = Note("n1", "Packing list", "Passport, charger", "c1", "m1", 1, 2)

    private fun page(data: NotesData) = rule.setContent {
        CupcakeTheme(reduceMotion = true) { NotesScreen(data, NotesActions(onSearch = { searches += it })) }
    }

    private fun editor(note: Note?, onOpenChat: (() -> Unit)?) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            NoteEditorContent(
                note,
                onSave = { title, body -> saved += title to body },
                onDelete = { deleted += note?.id.orEmpty() },
                onOpenChat = onOpenChat
            )
        }
    }

    @Test
    fun `with no notes, the page says how to make one`() {
        page(NotesData(loading = false))
        rule.onNodeWithText("No notes yet").assertIsDisplayed()
        rule.onAllNodesWithText("Search notes").fetchSemanticsNodes().let { assertThat(it).isEmpty() }
    }

    @Test
    fun `notes show where they came from, and typing searches`() {
        page(NotesData(loading = false, notes = listOf(note), any = true))
        rule.onNodeWithText("Packing list").assertIsDisplayed()
        rule.onNodeWithText("From a chat", substring = true).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("pack")
        rule.waitForIdle()
        assertThat(searches.last()).isEqualTo("pack")
    }

    @Test
    fun `a search without results says so`() {
        page(NotesData(loading = false, query = "zz", any = true))
        rule.onNodeWithText("No notes match.").assertIsDisplayed()
    }

    @Test
    fun `the editor saves, deletes and opens the chat`() {
        editor(note) { chats += "c1" }
        rule.onNodeWithText("Edit note").assertIsDisplayed()
        rule.onNodeWithText("Save").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithText("Open chat").performClick()
        assertThat(saved).containsExactly("Packing list" to "Passport, charger")
        assertThat(deleted).containsExactly("n1")
        assertThat(chats).containsExactly("c1")
    }

    @Test
    fun `a new note can be saved once it has some text`() {
        editor(null, onOpenChat = null)
        rule.onNodeWithText("New note").assertIsDisplayed()
        rule.onAllNodesWithText("Delete").fetchSemanticsNodes().let { assertThat(it).isEmpty() }
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("Milk")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        assertThat(saved).containsExactly("" to "Milk")
    }
}
