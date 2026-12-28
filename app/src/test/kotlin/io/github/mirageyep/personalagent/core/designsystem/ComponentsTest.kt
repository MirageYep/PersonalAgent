package io.github.mirageyep.personalagent.core.designsystem

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceChip
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ComponentsTest {
    @get:Rule
    val rule = createComposeRule()

    private val field get() = rule.onNode(hasSetTextAction())

    @Test
    fun `the composer keeps its height for Chinese, grows with its lines, and search is one touch target high`() {
        rule.setContent {
            CupcakeTheme {
                Column(Modifier.width(380.dp)) {
                    Composer(rememberTextFieldState(), {}, Modifier.testTag("composer"), minLines = 1)
                    // Chinese text is taller than Latin text in the same style.
                    Composer(rememberTextFieldState("今天天气怎么样？"), {}, Modifier.testTag("chinese"), minLines = 1)
                    Composer(rememberTextFieldState("a\nb\nc"), {}, Modifier.testTag("lines"), minLines = 1)
                    Composer(rememberTextFieldState(), {}, Modifier.testTag("two"), minLines = 2)
                    SearchField("", {}, "Search", Modifier.testTag("search"))
                }
            }
        }
        fun height(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().height
        // A line of text above a row of controls as high as a touch target.
        assertThat(height("composer")).isGreaterThan(48.dp + 20.dp)
        assertThat(height("chinese").value).isWithin(1f).of(height("composer").value)
        assertThat(height("lines")).isGreaterThan(height("composer") + 32.dp)
        assertThat(height("two")).isGreaterThan(height("composer") + 16.dp)
        rule.onNodeWithTag("search").assertHeightIsEqualTo(48.dp)
    }

    @Test
    fun `what is typed while an older text comes back is kept`() {
        var text by mutableStateOf("")
        val sent = mutableListOf<String>()
        rule.setContent { CupcakeTheme { SearchField(text, { sent += it }, "Search") } }
        field.performTextInput("a")
        rule.waitForIdle()
        field.performTextInput("b")
        rule.waitForIdle()
        assertThat(sent).containsExactly("a", "ab").inOrder()
        text = "a" // the first report arrives late
        rule.waitForIdle()
        field.assertTextContains("ab")
        text = "ab"
        rule.waitForIdle()
        text = "reset" // and this one comes from somewhere else
        rule.waitForIdle()
        field.assertTextContains("reset")
        rule.onNodeWithContentDescription("Clear search").performClick()
        assertThat(sent.last()).isEmpty()
    }

    private fun launchChoice(count: Int): () -> String? {
        var selected by mutableStateOf<String?>(null)
        val choices =
            listOf(Choice(null, "Automatic", "Picks one")) +
                (1..count).map { Choice("$it", "Model $it", group = if (it <= count / 2) "First" else "Second") }
        rule.setContent {
            CupcakeTheme { ChoiceRow("Helper model", choices, selected, { selected = it }, about = "What it does") }
        }
        return { selected }
    }

    @Test
    fun `a choice opens a sheet that can be searched, and closes with the answer`() {
        val selected = launchChoice(40)
        rule.onNodeWithText("What it does").assertDoesNotExist()
        rule.onNodeWithText("Automatic").performClick()
        rule.onNodeWithText("What it does").assertIsDisplayed()
        rule.onNodeWithText("FIRST").assertIsDisplayed()
        field.performTextInput("model 33")
        rule.waitForIdle()
        rule.onNodeWithText("Model 1").assertDoesNotExist()
        rule.onNodeWithText("SECOND").assertIsDisplayed()
        rule.onNodeWithText("Model 33").performClick()
        rule.waitForIdle()
        assertThat(selected()).isEqualTo("33")
        rule.onNodeWithText("What it does").assertDoesNotExist()
        rule.onNodeWithText("Model 33 · Second").assertIsDisplayed()
    }

    @Test
    fun `a chip says whether one or several can be chosen`() {
        rule.setContent {
            CupcakeTheme {
                Column {
                    ChoiceChip("Every day", selected = true, onClick = {})
                    ChoiceChip("Mon", selected = false, onClick = {}, several = true)
                }
            }
        }
        fun role(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().config[SemanticsProperties.Role]
        assertThat(role("Every day") to role("Mon")).isEqualTo(Role.RadioButton to Role.Checkbox)
        rule.onNodeWithText("Every day").assertIsSelected()
        rule.onNodeWithText("Mon").assertIsNotSelected()
    }

    @Test
    fun `a short list needs no search`() {
        launchChoice(4)
        rule.onNodeWithText("Automatic").performClick()
        rule.onNodeWithText("Model 4").assertIsDisplayed()
        field.assertDoesNotExist()
    }
}
