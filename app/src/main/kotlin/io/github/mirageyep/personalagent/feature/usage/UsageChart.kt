package io.github.mirageyep.personalagent.feature.usage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.usage.UsageBar
import kotlin.math.roundToInt

private val PlotHeight = 160.dp
private val MaxBarWidth = 24.dp
private val BarGap = 2.dp
private val BarCorner = 4.dp

/** Also the height of the least cost above 0, of the mark for an unknown one and of the line below the selected bar. */
private val MarkHeight = 2.dp
private val MarkWidth = 8.dp

/**
 * A bar per day or month, from $0 up. A tap or a slide sideways selects a bar, which gets a line below it. For TalkBack
 * the chart is one slider: [label] says what it shows, [line] what the selected bar stands for.
 */
@Composable
internal fun UsageChart(
    bars: List<UsageBar>,
    selected: Int,
    onSelect: (Int) -> Unit,
    label: String,
    line: String,
    dateText: (UsageBar) -> String,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val axis = remember(bars) { UsageAxis.of(bars.maxOf { it.amount.costUsd ?: 0.0 }) }
    val steps = listOf(axis.step, axis.top).map { measurer.measure(UsageAxis.label(it), style, maxLines = 1) }
    val dates =
        listOf(0, bars.lastIndex / 2, bars.lastIndex).distinct()
            .map { it to measurer.measure(dateText(bars[it]), style, maxLines = 1) }
    val density = LocalDensity.current
    val gutter = with(density) { steps.maxOf { it.size.width } + Spacing.s.toPx() }
    val datesHeight = with(density) { dates.maxOf { it.second.size.height }.toDp() }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelected by rememberUpdatedState(selected)

    fun barAt(x: Float, width: Int) =
        ((x - gutter) / ((width - gutter) / bars.size)).toInt().coerceIn(0, bars.lastIndex)

    val colors = MaterialTheme.colorScheme
    Canvas(
        modifier
            .fillMaxWidth()
            .height(PlotHeight + Spacing.s + datesHeight)
            .pointerInput(bars.size, gutter) {
                detectTapGestures { currentOnSelect(barAt(it.x, size.width)) }
            }
            .pointerInput(bars.size, gutter) {
                detectHorizontalDragGestures(onDragStart = { currentOnSelect(barAt(it.x, size.width)) }) { change, _ ->
                    currentOnSelect(barAt(change.position.x, size.width))
                }
            }
            .semantics {
                contentDescription = label
                stateDescription = line
                progressBarRangeInfo =
                    ProgressBarRangeInfo(selected.toFloat(), 0f..bars.lastIndex.toFloat(), maxOf(bars.size - 2, 0))
                setProgress { target ->
                    // TalkBack may ask for less than one bar; a swipe still moves on by one.
                    val nearest = target.roundToInt().coerceIn(0, bars.lastIndex)
                    val step = if (target > currentSelected) 1 else -1
                    val next = if (nearest == currentSelected &&
                        target != nearest.toFloat()
                    ) {
                        nearest + step
                    } else {
                        nearest
                    }
                    currentOnSelect(next.coerceIn(0, bars.lastIndex))
                    true
                }
            }
    ) {
        val plot = Plot(gutter, steps.last().size.height / 2f, size.width, PlotHeight.toPx(), bars.size)
        grid(plot, steps, colors.outlineVariant)
        bars.forEachIndexed { i, bar ->
            val cost = bar.amount.costUsd
            when {
                cost != null && cost > 0 ->
                    column(plot, i, (cost / axis.top.toDouble()).toFloat(), barWidth(plot), colors.primary)

                cost == null && bar.amount.calls > 0 -> mark(
                    plot.center(i),
                    plot.bottom,
                    barWidth(plot),
                    colors.outline
                )
            }
        }
        // The line below the bar, so that the selection does not depend on a color.
        mark(
            plot.center(selected),
            plot.bottom + Spacing.xs.toPx() + MarkHeight.toPx(),
            markWidth(plot),
            colors.onSurface
        )
        dates(plot, dates, plot.bottom + Spacing.s.toPx())
    }
}

/** Where the bars stand, in pixels. */
private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float, count: Int) {
    val slot = (right - left) / count

    fun center(bar: Int) = left + slot * (bar + 0.5f)
}

private fun DrawScope.barWidth(plot: Plot) = (plot.slot - BarGap.toPx()).coerceIn(1.dp.toPx(), MaxBarWidth.toPx())

private fun DrawScope.markWidth(plot: Plot) = maxOf(barWidth(plot), MarkWidth.toPx())

/** The baseline and a line at each step, with the step's amount before it. */
private fun DrawScope.grid(plot: Plot, steps: List<TextLayoutResult>, color: Color) {
    fun line(y: Float) = drawLine(color, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1.dp.toPx())
    line(plot.bottom)
    steps.forEachIndexed { i, text ->
        val y = plot.bottom - (plot.bottom - plot.top) * (i + 1) / steps.size
        line(y)
        drawText(text, topLeft = Offset(plot.left - Spacing.s.toPx() - text.size.width, y - text.size.height / 2f))
    }
}

/** A bar of [share] of the plot's height, round on top. */
private fun DrawScope.column(plot: Plot, bar: Int, share: Float, width: Float, color: Color) {
    val height = maxOf((plot.bottom - plot.top) * share, MarkHeight.toPx())
    val corner = CornerRadius(minOf(BarCorner.toPx(), width / 2, height))
    val rect = Rect(Offset(plot.center(bar) - width / 2, plot.bottom - height), Size(width, height))
    drawPath(Path().apply { addRoundRect(RoundRect(rect, topLeft = corner, topRight = corner)) }, color)
}

private fun DrawScope.mark(center: Float, bottom: Float, width: Float, color: Color) {
    val height = MarkHeight.toPx()
    drawRect(color, Offset(center - width / 2, bottom - height), Size(width, height))
}

/** The dates of the first, the middle and the last bar; the middle one only where it has room. */
private fun DrawScope.dates(plot: Plot, dates: List<Pair<Int, TextLayoutResult>>, top: Float) {
    fun left(at: Pair<Int, TextLayoutResult>) =
        (plot.center(at.first) - at.second.size.width / 2f).coerceIn(plot.left, plot.right - at.second.size.width)
    val gap = Spacing.m.toPx()

    fun touch(a: Pair<Int, TextLayoutResult>, b: Pair<Int, TextLayoutResult>) =
        left(a) + a.second.size.width + gap > left(b)
    val crowded = dates.size == 3 && (touch(dates[0], dates[1]) || touch(dates[1], dates[2]))
    val shown = if (crowded) listOf(dates.first(), dates.last()) else dates
    shown.forEach { drawText(it.second, topLeft = Offset(left(it), top)) }
}
