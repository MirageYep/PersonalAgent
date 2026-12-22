package io.github.mirageyep.personalagent.feature.usage

import java.math.BigDecimal
import kotlin.math.floor
import kotlin.math.log10

/**
 * The scale of the cost chart. It starts at 0 and has a line at one and at two [step]s, the smallest of 1, 2, 2.5 and
 * 5 × 10ⁿ dollars that leaves room for the highest bar.
 */
data class UsageAxis(val step: BigDecimal) {
    val top: BigDecimal get() = step + step

    companion object {
        private val STEPS = listOf("1", "2", "2.5", "5", "10").map(::BigDecimal)

        /** [max] is the highest cost. When everything was free, any scale fits. */
        fun of(max: Double): UsageAxis {
            if (max <= 0) return UsageAxis(BigDecimal("0.01"))
            val power = floor(log10(max / 2)).toInt()
            val highest = BigDecimal.valueOf(max)
            // One power lower first: rounding can put the logarithm just above a whole number.
            val steps = listOf(power - 1, power).flatMap { p -> STEPS.map { it.scaleByPowerOfTen(p) } }
            return UsageAxis(steps.first { it + it >= highest })
        }

        /** "$1", "$2.50", "$0.25", "$0.005": in full, with cents unless they are zero. */
        fun label(usd: BigDecimal): String {
            val short = usd.stripTrailingZeros()
            return "$" + (if (short.scale() <= 0) short.setScale(0) else short.setScale(maxOf(2, short.scale())))
                .toPlainString()
        }
    }
}
