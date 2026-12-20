package io.github.mirageyep.personalagent.screenshots

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.tools.shell.ProbeResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.chat.ThreadToolsContent
import io.github.mirageyep.personalagent.feature.tools.ProbeState
import io.github.mirageyep.personalagent.feature.tools.TermuxSetupActions
import io.github.mirageyep.personalagent.feature.tools.TermuxSetupScreen
import io.github.mirageyep.personalagent.feature.tools.ToolsSettingsScreen
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Coding tools settings, Termux setup and the thread's tools sheet (PLAN §9.2.8). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1400dp-xhdpi")
class ToolsScreensScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(name: String, darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) { content() } }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage(
            "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)
            )
        )
    }

    private val settings = AppSettings(
        toolPolicies = mapOf(
            CodingTools.SEARCH_TEXT to ToolPolicy.ASK,
            CodingTools.WRITE_FILE to ToolPolicy.OFF
        )
    )
    private val ready = ShellStatus(ShellReadiness.READY, "0.118.3")

    @Test
    fun tools_settings() = snap("tools_settings") { ToolsSettingsScreen(settings, ready, {}, {}, {}) }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-night-xhdpi")
    fun tools_settings_dark() = snap("tools_settings_dark", darkTheme = true) {
        ToolsSettingsScreen(settings, ShellStatus(ShellReadiness.NEEDS_PERMISSION, "0.118.3"), {}, {}, {})
    }

    @Test
    fun tools_settings_notifications_off() = snap("tools_settings_notifications_off") {
        ToolsSettingsScreen(
            settings.copy(webSearch = false),
            ready,
            {},
            {},
            {},
            notificationsOn = false,
            exactAlarms = false
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1400dp-xhdpi")
    fun tools_settings_zh() = snap("tools_settings_zh") { ToolsSettingsScreen(settings, ready, {}, {}, {}) }

    @Test
    fun termux_setup_missing() = snap("termux_setup_missing") {
        TermuxSetupScreen(
            ShellStatus(ShellReadiness.NOT_INSTALLED),
            ProbeState.Idle,
            "io.github.mirageyep.personalagent",
            TermuxSetupActions()
        )
    }

    @Test
    fun termux_setup_ready() = snap("termux_setup_ready") {
        TermuxSetupScreen(
            ready,
            ProbeState.Done(ProbeResult.Ready(420, "5.2.37", python = true, git = false, node = false)),
            "io.github.mirageyep.personalagent",
            TermuxSetupActions()
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1400dp-xhdpi")
    fun termux_setup_zh() = snap("termux_setup_zh") {
        TermuxSetupScreen(
            ready,
            ProbeState.Done(ProbeResult.Failed(ShellFailure.EXTERNAL_APPS_OFF)),
            "io.github.mirageyep.personalagent",
            TermuxSetupActions()
        )
    }

    @Test
    @Config(qualifiers = PHONE)
    fun thread_tools_sheet() = snap("thread_tools_sheet") {
        Surface {
            ThreadToolsContent(
                ChatUiState(
                    loading = false,
                    toolsOn = true,
                    termux = ready,
                    workspaceDir = "demo",
                    toolGrants = listOf(CodingTools.RUN_SHELL)
                ),
                {},
                {},
                {},
                {},
                {}
            )
        }
    }
}
