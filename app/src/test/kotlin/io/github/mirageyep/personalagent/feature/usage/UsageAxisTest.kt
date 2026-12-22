package io.github.mirageyep.personalagent.feature.usage

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.math.BigDecimal
import org.junit.Test

class UsageAxisTest {
    private fun labels(max: Double) = UsageAxis.of(max).let { listOf(it.step, it.top).map(UsageAxis::label) }

    @Test
    fun `the lines are at round amounts above the highest bar`() {
        assertThat(labels(0.42)).containsExactly("$0.25", "$0.50").inOrder()
        assertThat(labels(0.5)).containsExactly("$0.25", "$0.50").inOrder()
        assertThat(labels(0.51)).containsExactly("$0.50", "$1").inOrder()
        assertThat(labels(1.5)).containsExactly("$1", "$2").inOrder()
        assertThat(labels(3.0)).containsExactly("$2", "$4").inOrder()
        assertThat(labels(4.4)).containsExactly("$2.50", "$5").inOrder()
        assertThat(labels(20.0)).containsExactly("$10", "$20").inOrder()
        assertThat(labels(1_700.0)).containsExactly("$1000", "$2000").inOrder()
        assertThat(labels(0.0043)).containsExactly("$0.0025", "$0.005").inOrder()
        assertThat(labels(0.00002)).containsExactly("$0.00001", "$0.00002").inOrder()
    }

    @Test
    fun `free calls have a scale too`() {
        assertThat(labels(0.0)).containsExactly("$0.01", "$0.02").inOrder()
    }

    @Test
    fun `one day at a thousand times the rest sets the scale`() {
        val days = List(29) { 0.02 } + 20.0
        assertThat(labels(days.max())).containsExactly("$10", "$20").inOrder()
    }

    @Test
    fun `every cost fits, and fills at least 40 percent of the height`() {
        var cost = 0.000001
        while (cost < 100_000) {
            val top = UsageAxis.of(cost).top
            assertWithMessage("$cost").that(top).isAtLeast(BigDecimal.valueOf(cost))
            assertWithMessage("$cost").that(cost / top.toDouble()).isAtLeast(0.4)
            cost *= 1.037
        }
    }
}
