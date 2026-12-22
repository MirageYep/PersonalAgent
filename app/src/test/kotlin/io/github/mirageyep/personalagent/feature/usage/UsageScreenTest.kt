package io.github.mirageyep.personalagent.feature.usage

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.testing.UsageSamples
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h2400dp")
class UsageScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(UsageUiState())
    private val ranges = ArrayList<UsageRange>()
    private var exports = 0

    private fun show(events: List<UsageEvent>, range: UsageRange = UsageRange.MONTH) {
        state = UsageUiState(range, UsageSamples.report(events, range))
        rule.setContent {
            CupcakeTheme {
                UsageScreen(state, onBack = {}, onRange = { ranges += it }, onOpenPrices = {}, onExport = { exports++ })
            }
        }
    }

    private fun chart(label: String = "Cost per day") = rule.onNodeWithContentDescription(label)

    private fun SemanticsNodeInteraction.line() =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private fun SemanticsNodeInteraction.position() =
        fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current.toInt()

    private val calls =
        listOf(
            UsageSamples.call(1, cost = 0.5),
            UsageSamples.call(3, usage = TokenUsage(), cost = null),
            UsageSamples.call(22, cost = 1.25),
            UsageSamples.call(22, usage = TokenUsage(), cost = null, hour = 8)
        )

    @Test
    fun `a tap or a slide selects the nearest bar, and today's is selected first`() {
        show(calls)
        assertThat(chart().line()).isEqualTo("Dec 22: $1.25, 2 calls · 1 without a cost")
        chart().performTouchInput { click(Offset(1f, 20f)) }
        assertThat(chart().line()).isEqualTo("Dec 1: $0.50, 1 call")
        // To the right edge, over days that are still to come.
        chart().performTouchInput {
            down(centerLeft)
            moveTo(center)
            moveTo(Offset(width - 1f, centerY))
            up()
        }
        assertThat(chart().line()).isEqualTo("Dec 31: $0, 0 calls")
        assertThat(chart().position()).isEqualTo(30)
    }

    @Test
    fun `every bar can be reached step by step, and an unknown cost is not $0`() {
        show(calls)
        val lines = LinkedHashSet<String?>()
        chart().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        repeat(31) {
            lines += chart().line()
            val next = chart().position() + 1f
            chart().performSemanticsAction(SemanticsActions.SetProgress) { it(next) }
        }
        assertThat(lines).hasSize(31)
        assertThat(lines).contains("Dec 3: Cost unknown, 1 call")
        assertThat(chart().position()).isEqualTo(30)
    }

    @Test
    fun `with two bars a swipe of TalkBack still moves on`() {
        val november = calls.first().copy(id = "nov", at = calls.first().at - 5L * 86_400_000)
        show(calls + november, UsageRange.ALL)
        val chart = chart("Cost per month")
        assertThat(chart.line()).isEqualTo("Dec 2026: $1.75, 4 calls · 2 without a cost")
        // Without steps between the ends, TalkBack asks for a twentieth of the way.
        chart.performSemanticsAction(SemanticsActions.SetProgress) { it(0.95f) }
        assertThat(chart.line()).isEqualTo("Nov 2026: $0.50, 1 call")
        chart.performSemanticsAction(SemanticsActions.SetProgress) { it(0.05f) }
        assertThat(chart.position()).isEqualTo(1)
        chart.performSemanticsAction(SemanticsActions.SetProgress) { it(1.05f) }
        assertThat(chart.position()).isEqualTo(1)
    }

    @Test
    fun `without a known cost there is no chart and no $0`() {
        show(listOf(UsageSamples.call(3, UsageSamples.models.last(), cost = null)))
        chart().assertDoesNotExist()
        rule.onNodeWithText("$0", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Not included: 1 call of a model without a price", substring = true).assertExists()
    }

    @Test
    fun `an estimate is named also when it is $0`() {
        val report = UsageSamples.report(calls)
        val free = report.summary.total.copy(estimated = 3, estimatedUsd = 0.0)
        show(calls)
        rule.onNodeWithText("is an estimate", substring = true).assertDoesNotExist()
        state = UsageUiState(UsageRange.MONTH, report.copy(summary = report.summary.copy(total = free)))
        rule.onNodeWithText("About $0 of this is an estimate at today's prices, for 3 calls", substring = true)
            .assertExists()
    }

    @Test
    fun `an export starts once, and is offered unless there was never a call`() {
        show(calls)
        rule.onNodeWithText("Export as CSV").performScrollTo().performClick()
        assertThat(exports).isEqualTo(1)
        state = state.copy(exporting = true)
        rule.onNodeWithText("Working…").performClick()
        assertThat(exports).isEqualTo(1)
        state = UsageUiState(UsageRange.MONTH, UsageSamples.report(emptyList()))
        rule.onNodeWithText("No calls in this period.").assertExists()
        rule.onNodeWithText("Export as CSV").assertExists()
        state = UsageUiState(empty = true)
        rule.onNodeWithText("Export as CSV").assertDoesNotExist()
        rule.onNodeWithText("Update prices").assertExists()
    }

    @Test
    fun `the lists follow the chips, and a new range keeps the old numbers until its own are there`() {
        show(UsageSamples.month)
        rule.onNodeWithText("DeepSeek Flash").assertExists()
        rule.onNodeWithText("Purpose").performScrollTo().performClick()
        rule.onNodeWithText("Chat titles").assertExists()
        rule.onNodeWithText("DeepSeek Flash").assertDoesNotExist()
        rule.onNodeWithText("Day").performClick()
        rule.onNodeWithText("Dec 22").assertExists()
        rule.onNodeWithText("All time").performScrollTo().performClick()
        assertThat(ranges).containsExactly(UsageRange.ALL)
        state = state.copy(range = UsageRange.ALL)
        rule.waitForIdle()
        chart().assertExists()
        state = UsageUiState(UsageRange.ALL, UsageSamples.report(UsageSamples.month, UsageRange.ALL))
        rule.waitForIdle()
        // All of it is one month: one bar, which stays selected.
        chart("Cost per month").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertThat(chart("Cost per month").position()).isEqualTo(0)
        rule.onNodeWithText("Month").assertExists()
    }
}
