package io.github.mirageyep.personalagent.feature.settings

import android.app.Application
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.ui.SecureWindow
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.feature.personas.ModelChoice
import io.github.mirageyep.personalagent.feature.personas.levelsFor
import io.github.mirageyep.personalagent.feature.switcher.effortChoices
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SettingsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(AppSettings())
    private val edit: SettingsEdit = { settings = it(settings) }

    @Test
    fun `appearance and chat settings change what they say`() {
        rule.setContent {
            CupcakeTheme {
                Column {
                    Box(Modifier.weight(1f)) {
                        AppearanceScreen(settings, edit, {})
                    }
                    Box(Modifier.weight(1f)) {
                        ChatSettingsScreen(settings, edit, {})
                    }
                }
            }
        }
        rule.onNodeWithText("Dark").performClick()
        assertThat(settings.themeMode).isEqualTo(ThemeMode.DARK)
        rule.onNodeWithText("Wallpaper colors").performClick()
        assertThat(settings.dynamicColor).isTrue()
        rule.onNodeWithText("Enter sends the message").performClick()
        rule.onNodeWithText("Show thinking").performScrollTo().performClick()
        assertThat(settings.enterToSend to settings.showThinking).isEqualTo(true to false)
        assertThat(settings.defaultEffort).isNull()
        assertThat(ReasoningEffort.COMMON).contains(ReasoningEffort.AUTO)
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun `levels that only the user's models have can be chosen everywhere, and are shown as they are`() {
        val turbo = ReasoningEffort.of("turbo")!!
        val slow = ReasoningEffort.of("slow")!!
        val caps = ModelCapabilities(reasoning = true, reasoningEfforts = listOf(turbo, ReasoningEffort.LOW))
        val models = listOf(ModelChoice("a", "A", "Relay", capabilities = caps), ModelChoice("b", "B", "Relay"))
        assertThat(models.levelsFor("a", null)).containsExactly(turbo, ReasoningEffort.LOW).inOrder()
        assertThat(models.levelsFor("a", slow)).containsExactly(turbo, ReasoningEffort.LOW, slow).inOrder()
        assertThat(models.levelsFor("b", null)).isEmpty()
        // Any model may answer.
        assertThat(models.levelsFor(null, slow)).isEqualTo(ReasoningEffort.COMMON + turbo + slow)

        settings = settings.copy(defaultEffort = turbo)
        var choices = emptyList<Choice<ReasoningEffort?>>()
        rule.setContent {
            choices = effortChoices("Default", listOf(ReasoningEffort.LOW, turbo))
            CupcakeTheme(reduceMotion = true) {
                ChatSettingsScreen(settings, edit, {}, levels = models.levelsFor(null, settings.defaultEffort))
            }
        }
        rule.onNodeWithText("turbo").performScrollTo().assertIsDisplayed()
        // The app has no word of its own for it, so there is nothing to say twice.
        assertThat(choices.map { it.label to it.supporting })
            .containsExactly("Default" to null, "Low" to "low", "turbo" to null).inOrder()
    }

    @Test
    fun `the secure flag stays until nobody needs it`() {
        var setting by mutableStateOf(false)
        var editor by mutableStateOf(false)
        rule.setContent {
            SecureWindow(enabled = setting)
            if (editor) SecureWindow()
        }

        fun secure(): Boolean {
            rule.waitForIdle()
            return rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        }
        assertThat(secure()).isFalse()
        editor = true
        assertThat(secure()).isTrue()
        setting = true
        editor = false
        assertThat(secure()).isTrue()
        setting = false
        assertThat(secure()).isFalse()
    }

    @Test
    fun `every listed license has its text`() {
        val folder = File("src/main/assets/licenses")
        val entries = Json.decodeFromString<List<ThirdParty>>(File(folder, "third_party.json").readText())
        assertThat(entries).isNotEmpty()
        entries.forEach { assertThat(File(folder, it.file).readText().length).isGreaterThan(500) }
        assertThat(entries.map { it.file }.toSet() + "third_party.json").isEqualTo(folder.list()!!.toSet())
    }
}
