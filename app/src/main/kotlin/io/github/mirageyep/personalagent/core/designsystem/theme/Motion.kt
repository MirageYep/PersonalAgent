package io.github.mirageyep.personalagent.core.designsystem.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.staticCompositionLocalOf

/** Motion tokens (docs/PLAN.md §6.4). */
object Durations {
    const val SHORT = 150
    const val MEDIUM = 250
    const val LONG = 400

    /** One full cycle of the streaming "breathing ring". */
    const val BREATHING_CYCLE = 1200
}

/** Starts fast and lands softly, for anything that crosses the screen. */
val EmphasizedEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** True when the user turned animations off; components must then use static indicators. */
val LocalReduceMotion = staticCompositionLocalOf { false }

fun Context.isReduceMotionEnabled(): Boolean =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
