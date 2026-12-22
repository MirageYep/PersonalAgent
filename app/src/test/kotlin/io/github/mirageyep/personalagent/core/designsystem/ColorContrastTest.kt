package io.github.mirageyep.personalagent.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeDarkColors
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeLightColors
import org.junit.Test

/** WCAG AA (4.5:1) for every text/background pairing the UI uses (PLAN §6.2, §6.6). */
class ColorContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun pairs(c: ColorScheme): Map<String, Pair<Color, Color>> = mapOf(
        "onBackground/background" to (c.onBackground to c.background),
        "onSurface/surface" to (c.onSurface to c.surface),
        "onSurfaceVariant/surface" to (c.onSurfaceVariant to c.surface),
        "onSurfaceVariant/surfaceContainerHighest" to (c.onSurfaceVariant to c.surfaceContainerHighest),
        "onSurface/surfaceContainerLowest" to (c.onSurface to c.surfaceContainerLowest),
        "primary/background" to (c.primary to c.background),
        "primary/surfaceContainer" to (c.primary to c.surfaceContainer),
        "onPrimary/primary" to (c.onPrimary to c.primary),
        "onPrimaryContainer/primaryContainer" to (c.onPrimaryContainer to c.primaryContainer),
        "onSecondary/secondary" to (c.onSecondary to c.secondary),
        "onSecondaryContainer/secondaryContainer" to (c.onSecondaryContainer to c.secondaryContainer),
        "tertiary/background" to (c.tertiary to c.background),
        "onTertiary/tertiary" to (c.onTertiary to c.tertiary),
        "onTertiaryContainer/tertiaryContainer" to (c.onTertiaryContainer to c.tertiaryContainer),
        "error/background" to (c.error to c.background),
        "onError/error" to (c.onError to c.error),
        "onErrorContainer/errorContainer" to (c.onErrorContainer to c.errorContainer),
        "inverseOnSurface/inverseSurface" to (c.inverseOnSurface to c.inverseSurface)
    )

    private fun assertAllPass(name: String, scheme: ColorScheme) {
        val failures =
            pairs(scheme).mapNotNull { (label, pair) ->
                val ratio = contrast(pair.first, pair.second)
                if (ratio < 4.5) "$label = ${"%.2f".format(ratio)}:1" else null
            }
        assertWithMessage("$name pairs below 4.5:1").that(failures).isEmpty()
    }

    /** WCAG 1.4.11 asks 3:1 of marks that carry meaning, such as a bar or the mark of an unknown cost. */
    @Test
    fun `chart marks stand out from their card`() {
        for ((name, c) in mapOf("light" to CupcakeLightColors, "dark" to CupcakeDarkColors)) {
            for ((mark, color) in mapOf("bar" to c.primary, "unknown" to c.outline, "selected" to c.onSurface)) {
                assertWithMessage("$name $mark").that(contrast(color, c.surfaceContainerLow)).isAtLeast(3.0)
            }
        }
    }

    @Test
    fun `light scheme meets AA`() = assertAllPass("light", CupcakeLightColors)

    @Test
    fun `dark scheme meets AA`() = assertAllPass("dark", CupcakeDarkColors)
}
