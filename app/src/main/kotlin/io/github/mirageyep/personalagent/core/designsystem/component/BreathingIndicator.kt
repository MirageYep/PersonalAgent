package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.Durations
import io.github.mirageyep.personalagent.core.designsystem.theme.LocalReduceMotion

/** Streaming indicator: a small ring that slowly breathes. Static when the user turned animations off. */
@Composable
fun BreathingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val reduceMotion = LocalReduceMotion.current
    val phase by if (reduceMotion) {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    } else {
        rememberInfiniteTransition(label = "breathing").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(Durations.BREATHING_CYCLE / 2, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "breathingPhase"
        )
    }
    Canvas(modifier.size(size)) {
        val stroke = this.size.minDimension * 0.22f
        val radius = (this.size.minDimension - stroke) / 2f * phase
        drawCircle(color = color.copy(alpha = 0.35f + 0.65f * phase), radius = radius, style = Stroke(width = stroke))
    }
}
