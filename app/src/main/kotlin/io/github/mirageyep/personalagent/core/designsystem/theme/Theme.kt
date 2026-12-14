package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Cupcake's Material 3 theme.
 *
 * @param dynamicColor use wallpaper colors instead of the brand palette (off by default, PLAN §6.2). Typography,
 *   shapes and the memory accent stay the same either way.
 * @param reduceMotion overrides the system animator setting; null reads it from the device.
 */
@Composable
fun CupcakeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    reduceMotion: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme =
        when {
            dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
            dynamicColor -> dynamicLightColorScheme(context)
            darkTheme -> CupcakeDarkColors
            else -> CupcakeLightColors
        }
    val systemReduceMotion = remember(context) { context.isReduceMotionEnabled() }
    CompositionLocalProvider(LocalReduceMotion provides (reduceMotion ?: systemReduceMotion)) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CupcakeTypography,
            shapes = CupcakeShapes,
            motionScheme = MotionScheme.standard(),
            content = content
        )
    }
}
