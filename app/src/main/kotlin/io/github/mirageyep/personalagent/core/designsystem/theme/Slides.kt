package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

/*
 * How screens change: they move sideways (DEC-012). Nothing here asks about reduced motion, because Compose finishes
 * these at once when animations are turned off in the system.
 */

private val move = tween<IntOffset>(Durations.LONG, easing = EmphasizedEasing)
private val dim = tween<Float>(Durations.LONG, easing = EmphasizedEasing)

/** The screen below moves less than the one on top and is dimmed, so it looks further away. */
private const val PARALLAX = 4
private const val DIMMED = 0.5f

/** A new screen slides over the current one. */
fun AnimatedContentTransitionScope<*>.slideOver(): ContentTransform =
    slideIntoContainer(SlideDirection.Start, move) togetherWith
        slideOutOfContainer(SlideDirection.Start, move) { it / PARALLAX } + fadeOut(dim, targetAlpha = DIMMED)

/** The reverse of [slideOver]: the current screen leaves the way it came and uncovers the previous one. */
fun AnimatedContentTransitionScope<*>.slideBack(): ContentTransform =
    slideIntoContainer(SlideDirection.End, move) { it / PARALLAX } + fadeIn(dim, initialAlpha = DIMMED) togetherWith
        slideOutOfContainer(SlideDirection.End, move)

/** Neighbors, such as tabs or steps: both move by a full width, [forward] or backward in their order. */
fun AnimatedContentTransitionScope<*>.slideBeside(forward: Boolean): ContentTransform {
    val direction = if (forward) SlideDirection.Start else SlideDirection.End
    return slideIntoContainer(direction, move) togetherWith slideOutOfContainer(direction, move)
}
