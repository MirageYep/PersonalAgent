package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Test

class TaskCostTest {
    private val daily = Recurrence.daily(LocalTime.of(8, 0))
    private val anthropic = testProvider()

    /** $2 for a million tokens in, $10 for a million out. */
    private val model = testModel()

    private fun cost(
        recurrence: Recurrence = daily,
        week: Boolean = false,
        web: Boolean = false,
        searches: Int = 0,
        pricing: ModelPricing? = model.pricing
    ) = TaskCost.of(anthropic, model.copy(pricing = pricing), recurrence, week, web, searches)

    private fun Double?.isAbout(usd: Double) = assertThat(this).isWithin(1e-9).of(usd)

    @Test
    fun `what a run may read makes it dearer`() {
        cost()!!.from.isAbout(0.011)
        cost()!!.to.isAbout(0.036)
        cost(week = true)!!.to.isAbout(0.048)
        cost(web = true)!!.to.isAbout(0.08)
        cost(web = true, searches = 5)!!.to.isAbout(0.11)
        cost(web = true, searches = 1)!!.to.isAbout(0.09)
        cost(web = true, searches = 5)!!.from.isAbout(0.011)
        // The week and the web never go together.
        cost(week = true, web = true)!!.to.isAbout(0.048)
    }

    @Test
    fun `a month has up to 31 days`() {
        val time = LocalTime.of(8, 0)
        cost()!!.month.isAbout(0.036 * 31)
        cost(Recurrence.Weekly(setOf(DayOfWeek.MONDAY), time))!!.month.isAbout(0.036 * 31 / 7)
        cost(Recurrence.Monthly(31, time))!!.month.isAbout(0.036)
    }

    @Test
    fun `an unknown price is not a price of zero`() {
        assertThat(cost(pricing = null)).isNull()
        assertThat(cost(pricing = ModelPricing(inputPerMTok = 1.0))).isNull()
        assertThat(cost(pricing = ModelPricing(0.0, 0.0))).isEqualTo(TaskCost(0.0, 0.0, 0.0))
    }

    @Test
    fun `searches cost only where they have a price`() {
        val other = testProvider().copy(apiFormat = ApiFormat.OPENAI_CHAT)
        TaskCost.of(other, model, daily, withWeek = false, web = true, searches = 5)!!.to.isAbout(0.08)
    }
}
