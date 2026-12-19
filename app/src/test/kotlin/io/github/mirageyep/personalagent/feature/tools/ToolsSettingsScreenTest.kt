package io.github.mirageyep.personalagent.feature.tools

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Tools page's everyday, web and notification rows (PLAN §9.3.12). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ToolsSettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var settings by mutableStateOf(AppSettings())
    private var askedNotifications = 0
    private var askedExact = 0

    private fun show(notificationsOn: Boolean = true, exactAlarms: Boolean = true) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ToolsSettingsScreen(
                settings,
                ShellStatus(ShellReadiness.READY, "0.118.3"),
                { settings = it(settings) },
                {},
                {},
                notificationsOn = notificationsOn,
                exactAlarms = exactAlarms,
                onAllowNotifications = { askedNotifications++ },
                onExactAlarms = { askedExact++ }
            )
        }
    }

    private fun switch(title: String) = rule.onNode(isToggleable() and hasText(title)).performScrollTo()

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `the everyday switch turns the tools off and hides them`() {
        show()
        assertThat(count("Read web page")).isEqualTo(1)
        switch("Everyday tools").performClick()
        assertThat(settings.everydayTools).isFalse()
        assertThat(count("Read web page")).isEqualTo(0)
    }

    @Test
    fun `a tool's policy is picked in its sheet`() {
        show()
        rule.onNodeWithText("Read web page").performScrollTo().performClick()
        rule.onNodeWithText("Allow without asking (risky)").performClick()
        rule.waitForIdle()
        assertThat(ToolCatalog.policy(settings, EverydayTools.WEB_FETCH)).isEqualTo(ToolPolicy.AUTO)
    }

    @Test
    fun `web search and local addresses`() {
        show()
        assertThat(count("Searches per reply")).isEqualTo(1)
        switch("Web search with Claude").performClick()
        switch("Open local addresses").performClick()
        assertThat(settings.webSearch).isFalse()
        assertThat(settings.webFetchLocalNetwork).isTrue()
        assertThat(count("Searches per reply")).isEqualTo(0)
    }

    @Test
    fun `permission rows show only while something is off`() {
        show(notificationsOn = false, exactAlarms = false)
        rule.onNodeWithText("Notifications are off for Cupcake").performScrollTo().performClick()
        rule.onNodeWithText("Exact reminder times").performScrollTo().performClick()
        switch("Tell me when approval is needed").performClick()
        assertThat(askedNotifications to askedExact).isEqualTo(1 to 1)
        assertThat(settings.approvalNotifications).isFalse()
    }

    @Test
    fun `with everything allowed, there are no permission rows`() {
        show()
        assertThat(count("Notifications are off for Cupcake") + count("Exact reminder times")).isEqualTo(0)
    }
}
