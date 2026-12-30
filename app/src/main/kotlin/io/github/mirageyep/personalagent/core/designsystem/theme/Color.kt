package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/*
 * "Quiet paper" palette (docs/PLAN.md §6.2): warm paper neutrals, one calm sea-glass teal accent (primary),
 * a warm brown secondary, and an ember tertiary reserved for memory moments.
 */

/** What is written on, such as the composer: white paper on the page, and in the dark a little lighter than the page. */
val ColorScheme.paper: Color
    get() = if (surface.luminance() > 0.5f) surfaceContainerLowest else surfaceContainerLow

/** Buttons and fields that lie on [paper]. */
val ColorScheme.onPaperContainer: Color
    get() = if (surface.luminance() > 0.5f) surfaceContainer else surfaceContainerHigh

val CupcakeLightColors: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF2E6A63),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCDE8E2),
        onPrimaryContainer = Color(0xFF0E2F2B),
        inversePrimary = Color(0xFF8FD0C6),
        secondary = Color(0xFF7A5C46),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF1DFD1),
        onSecondaryContainer = Color(0xFF2E1A0C),
        tertiary = Color(0xFFA4492D),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDBCF),
        onTertiaryContainer = Color(0xFF3A0B00),
        background = Color(0xFFFBF8F3),
        onBackground = Color(0xFF1F1B16),
        surface = Color(0xFFFBF8F3),
        onSurface = Color(0xFF1F1B16),
        surfaceVariant = Color(0xFFE5DED5),
        onSurfaceVariant = Color(0xFF5C554C),
        surfaceTint = Color(0xFF2E6A63),
        inverseSurface = Color(0xFF34302A),
        inverseOnSurface = Color(0xFFF6F0E8),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF8C8378),
        outlineVariant = Color(0xFFD9D1C6),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFFBF8F3),
        surfaceDim = Color(0xFFDDD7CF),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F2EC),
        surfaceContainer = Color(0xFFF1ECE5),
        surfaceContainerHigh = Color(0xFFEBE5DD),
        surfaceContainerHighest = Color(0xFFE5DED5)
    )

val CupcakeDarkColors: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF8FD0C6),
        onPrimary = Color(0xFF003731),
        primaryContainer = Color(0xFF12504A),
        onPrimaryContainer = Color(0xFFABECE2),
        inversePrimary = Color(0xFF2E6A63),
        secondary = Color(0xFFE2C2AA),
        onSecondary = Color(0xFF422C1C),
        secondaryContainer = Color(0xFF5E4330),
        onSecondaryContainer = Color(0xFFFFDCC4),
        tertiary = Color(0xFFFFB59C),
        onTertiary = Color(0xFF5C1A04),
        tertiaryContainer = Color(0xFF7A3016),
        onTertiaryContainer = Color(0xFFFFDBCF),
        background = Color(0xFF141311),
        onBackground = Color(0xFFECE6DE),
        surface = Color(0xFF141311),
        onSurface = Color(0xFFECE6DE),
        surfaceVariant = Color(0xFF35322E),
        onSurfaceVariant = Color(0xFFCFC6BB),
        surfaceTint = Color(0xFF8FD0C6),
        inverseSurface = Color(0xFFECE6DE),
        inverseOnSurface = Color(0xFF34302A),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF988F84),
        outlineVariant = Color(0xFF4A453F),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF3A3733),
        surfaceDim = Color(0xFF141311),
        surfaceContainerLowest = Color(0xFF0F0E0C),
        surfaceContainerLow = Color(0xFF1B1A17),
        surfaceContainer = Color(0xFF201E1B),
        surfaceContainerHigh = Color(0xFF2A2825),
        surfaceContainerHighest = Color(0xFF35322E)
    )
