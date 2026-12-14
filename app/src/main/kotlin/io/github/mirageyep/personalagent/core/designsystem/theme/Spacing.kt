package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.ui.unit.dp

/** Spacing tokens (docs/PLAN.md §6.4). */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val huge = 48.dp

    /** Horizontal screen padding on compact widths; 24dp on medium and wider. */
    val screenCompact = 16.dp
    val screenMedium = 24.dp

    /** Reading content never grows wider than this. */
    val contentMaxWidth = 720.dp

    /** Minimum touch target, and the height of single-line input such as the composer and search. */
    val minTouchTarget = 48.dp

    /** Height of the top bar on every screen. */
    val topBarHeight = 56.dp
}
