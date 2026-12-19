package io.github.mirageyep.personalagent.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.feature.notes.NoteEditorContent
import io.github.mirageyep.personalagent.feature.notes.NotesActions
import io.github.mirageyep.personalagent.feature.notes.NotesData
import io.github.mirageyep.personalagent.feature.notes.NotesScreen
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Notes page and its editor (PLAN §9.3.5). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class NotesScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(name: String, content: @Composable () -> Unit) {
        composeRule.setContent { CupcakeTheme(reduceMotion = true) { content() } }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage(
            "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)
            )
        )
    }

    private val notes =
        listOf(
            Note(
                "n1",
                "Packing list",
                "Passport, charger, the blue scarf, two books for the train.",
                "c1",
                "m1",
                1,
                1_766_131_200_000
            ),
            Note(
                "n2",
                "Boiler",
                "Serviced in October by Wang. Code for the cupboard: ask the landlord.",
                null,
                null,
                1,
                1_765_000_000_000
            ),
            Note("n3", "菜谱", "番茄炒蛋：先炒蛋，盛出；再炒番茄，加盐和糖，倒回鸡蛋翻匀。", "c2", null, 1, 1_764_000_000_000)
        )

    @Test
    fun notes() = snap("notes") { NotesScreen(NotesData(loading = false, notes = notes, any = true), NotesActions()) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun notes_zh() = snap("notes_zh") {
        NotesScreen(NotesData(loading = false, notes = notes, any = true), NotesActions())
    }

    @Test
    fun notes_empty() = snap("notes_empty") { NotesScreen(NotesData(loading = false), NotesActions()) }

    @Test
    fun note_editor() = snap("note_editor") { NoteEditorContent(notes[0], { _, _ -> }, {}, onOpenChat = {}) }
}
