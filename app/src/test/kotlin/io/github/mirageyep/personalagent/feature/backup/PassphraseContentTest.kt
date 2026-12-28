package io.github.mirageyep.personalagent.feature.backup

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.testing.textOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PassphraseContentTest {
    @get:Rule
    val rule = createComposeRule()

    private var ask by mutableStateOf(PassphraseAsk.NEW)
    private val submitted = mutableListOf<String>()
    private val registry = SaveableStateRegistry(null) { true }

    private fun show(first: PassphraseAsk) {
        ask = first
        rule.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                CupcakeTheme { PassphraseContent(ask, busy = false, onSubmit = { submitted += it }, onCancel = {}) }
            }
        }
    }

    private fun type(field: String, text: String) = rule.onNodeWithText(field).performTextInput(text)

    @Test
    fun `a new passphrase needs twelve characters, twice the same`() {
        show(PassphraseAsk.NEW)
        val save = rule.onNodeWithText("Choose where to save")
        type("Passphrase", "elevenchars")
        type("Repeat it", "elevenchars")
        save.assertIsNotEnabled()

        type("Passphrase", "!")
        // What is still being typed is no mistake, until Enter says that it is done.
        rule.onNodeWithText("The two are not the same").assertDoesNotExist()
        rule.onNodeWithText("Repeat it").performImeAction()
        rule.onNodeWithText("The two are not the same").assertExists()
        save.assertIsNotEnabled()
        assertThat(submitted).isEmpty()

        type("Repeat it", "!")
        rule.onNodeWithText("The two are not the same").assertDoesNotExist()
        save.performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Repeat it").performImeAction()
        rule.waitForIdle()
        assertThat(submitted).containsExactly("elevenchars!")
    }

    @Test
    fun `a wrong passphrase is marked until it is changed`() {
        show(PassphraseAsk.OPEN)
        rule.onNodeWithText("Open").assertIsNotEnabled()
        // Any length: the file may come from somewhere else.
        type("Passphrase", "short")
        rule.onNodeWithText("Open").performScrollTo().performClick()
        rule.waitForIdle()
        assertThat(submitted).containsExactly("short")
        ask = PassphraseAsk.OPEN_WRONG
        rule.onNodeWithText("Wrong passphrase").assertExists()
        type("Passphrase", "er")
        rule.onNodeWithText("Wrong passphrase").assertDoesNotExist()
        rule.onNodeWithText("Passphrase").performImeAction()
        rule.waitForIdle()
        assertThat(submitted).containsExactly("short", "shorter").inOrder()
        rule.onNodeWithText("Wrong passphrase").assertExists()
    }

    @Test
    fun `nothing that is typed is saved`() {
        show(PassphraseAsk.NEW)
        type("Passphrase", "four random words")
        type("Repeat it", "four random words")
        rule.waitForIdle()
        // SecureTextFieldTest shows that this would find it.
        assertThat(textOf(registry.performSave())).doesNotContain("random")
    }
}
