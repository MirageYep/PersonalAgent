package io.github.mirageyep.personalagent.core.designsystem.component

import android.app.Application
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.then
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class LinkedTextFieldStateTest {
    @get:Rule
    val rule = createComposeRule()

    /** What the owner of the text was told. The field hears of it only through [value]. */
    private val told = mutableListOf<String>()
    private val received: List<String>
        get() {
            rule.waitForIdle()
            return told.toList()
        }
    private var value by mutableStateOf("")

    private val field get() = rule.onNode(hasSetTextAction())

    private fun show(start: String = "", only: InputTransformation? = null) {
        value = start
        rule.setContent {
            BasicTextField(rememberLinkedTextFieldState(value, { told += it }), inputTransformation = only)
        }
    }

    /** From the owner: something the field sent, or a change made elsewhere. */
    private fun arrives(text: String) {
        rule.runOnIdle { value = text }
        rule.waitForIdle()
    }

    private fun aSecondLater() {
        rule.mainClock.advanceTimeBy(1_100)
        rule.waitForIdle()
    }

    @Test
    fun `an old text that comes back late undoes nothing`() {
        show()
        for (letter in "cake") field.performTextInput(letter.toString())
        assertThat(received).containsExactly("c", "ca", "cak", "cake").inOrder()
        for (old in listOf("c", "ca", "cak")) {
            arrives(old)
            field.assertTextEquals("cake")
        }
        field.performTextInput("s")
        arrives("cake")
        field.assertTextEquals("cakes")
        arrives("cakes")
        field.assertTextEquals("cakes")
        assertThat(received.last()).isEqualTo("cakes")
        assertThat(received).hasSize(5)
    }

    @Test
    fun `a change from elsewhere replaces the text, and is not sent back`() {
        show("https://api.openai.com")
        arrives("https://api.openai.com/v1")
        field.assertTextEquals("https://api.openai.com/v1")
        assertThat(received).isEmpty()
        field.performTextInput("/")
        arrives("https://api.openai.com/v1/")
        arrives("https://api.anthropic.com")
        field.assertTextEquals("https://api.anthropic.com")
        assertThat(received).containsExactly("https://api.openai.com/v1/")
    }

    @Test
    fun `a letter that was deleted before it came back is deleted for the owner too`() {
        show("a")
        field.performTextInput("b")
        field.performTextReplacement("a")
        assertThat(received).containsExactly("ab", "a").inOrder()
        arrives("ab")
        field.assertTextEquals("a")
        arrives("a")
        field.assertTextEquals("a")
        assertThat(received).hasSize(2)
    }

    @Test
    fun `what the owner skipped does not hide a later change to the same text`() {
        show()
        field.performTextInput("k")
        field.performTextClearance()
        // The owner is at the empty text again before anybody looked, so nothing comes back.
        assertThat(received).containsExactly("k", "").inOrder()
        aSecondLater()
        arrives("sk-test-pasted")
        field.assertTextEquals("sk-test-pasted")
        arrives("")
        field.assertTextEquals("")
    }

    @Test
    fun `a change from elsewhere that meets typing leaves both sides with the same text`() {
        show("a")
        field.performTextInput("b")
        rule.waitForIdle()
        // The owner changed its text before it heard of the letter, so the letter comes last.
        arrives("elsewhere")
        field.assertTextEquals("elsewhere")
        arrives("ab")
        field.assertTextEquals("ab")
        assertThat(received).containsExactly("ab")
    }

    @Test
    fun `digits only, and no more than four of them`() {
        show(only = keepOnly(Char::isDigit).then(cutAt(4)))
        field.performTextInput("1a 2")
        field.assertTextEquals("12")
        field.performTextInput("x")
        field.performTextInput("3456")
        field.assertTextEquals("1234")
        // Nothing that is not saved was ever sent.
        assertThat(received).containsExactly("12", "1234").inOrder()
    }
}
