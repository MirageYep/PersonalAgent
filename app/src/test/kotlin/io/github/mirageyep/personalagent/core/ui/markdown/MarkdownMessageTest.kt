package io.github.mirageyep.personalagent.core.ui.markdown

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement, so that lines wrap
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class MarkdownMessageTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `growing text gets its full height at once, so the last line is never clipped`() {
        var text by mutableStateOf("One line.")
        val heights = mutableListOf<Int>()
        rule.setContent {
            CupcakeTheme {
                Box(Modifier.onSizeChanged { heights += it.height }) { MarkdownMessage(text, streaming = true) }
            }
        }
        rule.waitUntil(5_000) { (heights.lastOrNull() ?: 0) > 0 }
        rule.waitForIdle()
        val before = heights.last()
        heights.clear()
        text = "One line. " + "More words that wrap onto further lines. ".repeat(10)
        rule.waitForIdle() // delivers the state change
        rule.waitUntil(5_000) { heights.isNotEmpty() }
        rule.waitForIdle()
        assertThat(heights).hasSize(1) // an animation would report every height in between
        assertThat(heights.single()).isGreaterThan(before)
    }
}
