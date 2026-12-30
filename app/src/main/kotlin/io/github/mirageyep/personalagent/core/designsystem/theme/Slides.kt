package io.github.mirageyep.personalagent.core.designsystem.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/*
 * How screens change: they move sideways (DEC-012). Nothing here asks about reduced motion, because Compose finishes
 * these at once when animations are turned off in the system.
 */

private val move = tween<IntOffset>(Durations.LONG, easing = EmphasizedEasing)
private val dim = tween<Float>(Durations.LONG, easing = EmphasizedEasing)

/** The screen below moves less than the one on top and is dimmed, so it looks further away. */
private const val PARALLAX = 4
private const val DIMMED = 0.5f

/**
 * The edge of a page that slides over another one of the same color, a hairline instead of a shadow (PLAN §6.4). It lies
 * just outside of the page, so it is out of sight as soon as the page stands still. [left]: the page comes from the right.
 */
fun Modifier.slidingEdge(color: Color, left: Boolean): Modifier = drawBehind {
    val line = 1.dp.toPx()
    drawRect(color, topLeft = Offset(if (left) -line else size.width, 0f), size = Size(line, size.height))
}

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
