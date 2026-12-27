package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.component.QrCodeImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.qr.QrCodes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ExportOptionsTest {
    @get:Rule
    val rule = createComposeRule()

    private var shown = 0

    private fun dialog(fits: Boolean) = rule.setContent {
        CupcakeTheme(reduceMotion = true) { ExportOptionsDialog(fits, {}, {}, {}, { shown++ }, {}) }
    }

    @Test
    fun `an export that fits can be shown as a code`() {
        dialog(fits = true)
        rule.onNodeWithText("Show QR code").assertIsEnabled().performClick()
        assertThat(shown).isEqualTo(1)
        rule.onNodeWithText("Too much for a QR code", substring = true).assertDoesNotExist()
    }

    @Test
    fun `one that is too large says why it cannot`() {
        dialog(fits = false)
        rule.onNodeWithText("Show QR code").assertIsNotEnabled()
        rule.onNodeWithText("Too much for a QR code", substring = true).assertIsDisplayed()
    }

    /** The largest code on a narrow phone in the dark theme, as its pixels are on the screen. */
    @Test
    fun `the code on the screen can be read`() {
        val link = "personalagent://import?v=1&data=".padEnd(QrCodes.MAX_CHARS, 'x')
        rule.setContent {
            CupcakeTheme(darkTheme = true, reduceMotion = true) {
                QrCodeImage(checkNotNull(QrCodes.encode(link)), "code", Modifier.requiredWidth(328.dp))
            }
        }
        val picture = rule.onNodeWithContentDescription("code").captureToImage().toPixelMap()
        assertThat(picture.width).isAtLeast(800)
        // The white margin is part of it, and nothing is grey.
        assertThat(picture.buffer.toSet()).containsExactly(0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        assertThat(QrCodes.readAll(picture.buffer, picture.width, picture.height)).containsExactly(link)
    }
}
