package io.github.mirageyep.personalagent.feature.attachments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class PlusMenuTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `opens at the top again after a mode at the bottom was chosen`() {
        val chosen = mutableListOf<String>()
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                    PlusMenu(
                        onImage = {},
                        onFile = {},
                        terminal = false,
                        onTerminal = {},
                        modes = List(10) { ModeUi("m$it", "Mode $it") },
                        onMode = { chosen += it }
                    )
                }
            }
        }
        val plus = rule.onNodeWithContentDescription("Add to message")
        plus.performClick()
        rule.onNodeWithText("Image").assertIsDisplayed()
        rule.onNodeWithText("Mode 9").performScrollTo().performClick()
        assertThat(chosen).containsExactly("m9")
        plus.performClick()
        rule.onNodeWithText("Image").assertIsDisplayed()
    }
}
