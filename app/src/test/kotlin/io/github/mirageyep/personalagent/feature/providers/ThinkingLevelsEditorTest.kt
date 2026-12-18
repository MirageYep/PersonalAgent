package io.github.mirageyep.personalagent.feature.providers

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ThinkingLevelsEditorTest {
    @get:Rule
    val rule = createComposeRule()

    private var levels by mutableStateOf(listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH))
    private var default by mutableStateOf<ReasoningEffort?>(ReasoningEffort.HIGH)

    @Test
    fun `levels are picked by their API names, in order, and the default follows them`() {
        rule.setContent {
            CupcakeTheme {
                ThinkingLevelsEditor(levels, default, onLevels = { levels = it }, onDefault = { default = it })
            }
        }
        rule.onNodeWithContentDescription("xhigh, Extra high").performClick()
        rule.onNodeWithContentDescription("minimal, Minimal").performClick()
        assertThat(levels)
            .containsExactly(ReasoningEffort.MINIMAL, ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.XHIGH)
            .inOrder()

        // Leaving out the default level goes back to the provider's default.
        rule.onNodeWithContentDescription("high, High").performClick()
        assertThat(levels).doesNotContain(ReasoningEffort.HIGH)
        assertThat(default).isNull()
        rule.onNodeWithText("Provider default").assertIsSelected()

        // The second row: the levels to choose the default from.
        rule.onAllNodesWithText("xhigh")[1].performClick()
        assertThat(default).isEqualTo(ReasoningEffort.XHIGH)
    }

    @Test
    fun `any value the provider uses can be added, and only valid ones`() {
        levels = listOf(ReasoningEffort.LOW)
        rule.setContent {
            CupcakeTheme {
                ThinkingLevelsEditor(levels, default, onLevels = { levels = it }, onDefault = { default = it })
            }
        }
        rule.onNodeWithContentDescription("auto, Automatic").performClick()
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("two words")
        rule.onNodeWithText("Add").assertIsNotEnabled()
        field.performTextClearance()
        field.performTextInput("thinking")
        rule.onNodeWithText("Add").performClick()
        assertThat(levels.map { it.value }).containsExactly("low", "auto", "thinking").inOrder()
        // A value of the provider's own shows as a chip too, and goes away with a tap.
        rule.onNodeWithContentDescription("thinking").performClick()
        assertThat(levels.map { it.value }).containsExactly("low", "auto").inOrder()
    }
}
