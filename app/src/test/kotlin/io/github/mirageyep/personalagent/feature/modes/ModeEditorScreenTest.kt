package io.github.mirageyep.personalagent.feature.modes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.testing.testMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModeEditorScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val field get() = rule.onNode(hasSetTextAction())

    /** The editor with the [name] that the view model has sent back so far. */
    private fun show(name: () -> String, onName: (String) -> Unit) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ModeEditorScreen(
                ModeEditorState(loading = false, draft = testMode("m").copy(name = name())),
                ModeEditorActions(onName = onName)
            )
        }
    }

    @Test
    fun `a name that comes back late undoes nothing that was typed meanwhile`() {
        var back by mutableStateOf("")
        val typed = mutableListOf<String>()
        show({ back }) { typed += it }
        field.performTextInput("a")
        field.performTextInput("b")
        rule.runOnIdle { back = typed.first() }
        rule.waitForIdle()
        field.performTextInput("c")
        field.assertTextContains("abc")
        assertThat(typed.last()).isEqualTo("abc")
    }

    @Test
    fun `a name that is too long is cut in the field already, and never in the middle of an emoji`() {
        var name by mutableStateOf("")
        show({ name }) { name = it }
        val long = "x".repeat(39)
        field.performTextInput("$long🧁")
        field.assertTextContains(long)
        field.performTextInput("yz")
        field.assertTextContains("${long}y")
        assertThat(name).isEqualTo("${long}y")
    }
}
