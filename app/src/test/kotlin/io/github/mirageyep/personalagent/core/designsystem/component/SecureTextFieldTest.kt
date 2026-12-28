package io.github.mirageyep.personalagent.core.designsystem.component

import android.app.Application
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SecureTextFieldTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `a typed secret is not in the state that Android saves`() {
        val registry = SaveableStateRegistry(null) { true }
        var name by mutableStateOf("")
        var key by mutableStateOf("")
        composeRule.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                CupcakeTheme {
                    OutlinedTextField(rememberLinkedTextFieldState(name, { name = it }), Modifier.testTag("name"))
                    SecureTextField(key, { key = it }, revealed = false, modifier = Modifier.testTag("key"))
                }
            }
        }
        composeRule.onNodeWithTag("name").performTextInput("My relay")
        composeRule.onNodeWithTag("key").performTextInput("sk-test-typed")
        composeRule.waitForIdle()
        assertThat(key).isEqualTo("sk-test-typed")
        val saved = textOf(registry.performSave())
        // The other field shows that the test would see it.
        assertThat(saved).contains("My relay")
        assertThat(saved).doesNotContain("sk-test-typed")
    }

    /** Everything in the saved state; its containers do not print what is in them. */
    private fun textOf(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries.joinToString { "${textOf(it.key)}=${textOf(it.value)}" }
        is Iterable<*> -> value.joinToString { textOf(it) }
        is Array<*> -> value.joinToString { textOf(it) }
        is State<*> -> textOf(value.value)
        else -> value.toString()
    }
}
