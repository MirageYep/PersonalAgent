package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.mirageyep.personalagent.R

/*
 * Bundled variable fonts (SIL OFL, licenses in assets/licenses/). Chinese text falls back to the system CJK font (D1).
 * Newsreader: display and headlines. Inter: UI and body. JetBrains Mono: code.
 */

private fun variableFont(resId: Int, weight: Int) = Font(
    resId = resId,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight))
)

val NewsreaderFamily =
    FontFamily(variableFont(R.font.newsreader_variable, 400), variableFont(R.font.newsreader_variable, 500))

val InterFamily =
    FontFamily(
        variableFont(R.font.inter_variable, 400),
        variableFont(R.font.inter_variable, 500),
        variableFont(R.font.inter_variable, 600)
    )

val JetBrainsMonoFamily = FontFamily(variableFont(R.font.jetbrains_mono_variable, 400))

private fun style(family: FontFamily, size: Int, lineHeight: Int, weight: Int, letterSpacing: Double = 0.0) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = letterSpacing.sp
)

val CupcakeTypography =
    Typography(
        displayLarge = style(NewsreaderFamily, 57, 64, 400),
        displayMedium = style(NewsreaderFamily, 45, 52, 400),
        displaySmall = style(NewsreaderFamily, 36, 44, 400),
        headlineLarge = style(NewsreaderFamily, 32, 40, 400),
        headlineMedium = style(NewsreaderFamily, 28, 36, 400),
        headlineSmall = style(NewsreaderFamily, 24, 32, 400),
        titleLarge = style(InterFamily, 20, 28, 600),
        titleMedium = style(InterFamily, 16, 24, 600, 0.1),
        titleSmall = style(InterFamily, 14, 20, 600, 0.1),
        bodyLarge = style(InterFamily, 16, 24, 400),
        bodyMedium = style(InterFamily, 14, 20, 400, 0.1),
        bodySmall = style(InterFamily, 12, 16, 400, 0.2),
        labelLarge = style(InterFamily, 14, 20, 500, 0.1),
        labelMedium = style(InterFamily, 12, 16, 500, 0.4),
        labelSmall = style(InterFamily, 11, 16, 500, 0.5)
    )

/** Chat messages: like bodyLarge, with more room between the lines of longer texts. */
val MessageTextStyle = style(InterFamily, 16, 26, 400)

/** Code blocks and inline code. */
val CodeTextStyle = style(JetBrainsMonoFamily, 14, 20, 400)
