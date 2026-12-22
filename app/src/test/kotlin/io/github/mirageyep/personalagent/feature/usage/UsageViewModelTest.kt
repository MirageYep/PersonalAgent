package io.github.mirageyep.personalagent.feature.usage

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.UsageSamples
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UsageViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val usage = MemUsage()
    private val models = MemModels(*UsageSamples.models.toTypedArray())
    private val profile = MemProfile(UserProfile(timeZoneId = "UTC"))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): UsageViewModel {
        val providers = MemProviders(*UsageSamples.providers.toTypedArray())
        val vm = UsageViewModel(usage, models, providers, profile, Clock { UsageSamples.now }, dispatcher)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        return vm
    }

    @Test
    fun `it is empty until the first call and follows new ones`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.empty).isTrue()
        usage.record(UsageSamples.call(22, cost = 0.5))
        assertThat(vm.state.value.empty).isFalse()
        assertThat(vm.state.value.report!!.summary.total.costUsd).isEqualTo(0.5)
        usage.record(UsageSamples.call(21, cost = 0.25))
        assertThat(vm.state.value.report!!.summary.total.costUsd).isEqualTo(0.75)
    }

    @Test
    fun `a range covers its days, and a new price changes only the estimates`() = runTest(dispatcher) {
        val flash = UsageSamples.models.last()
        usage.record(UsageSamples.call(22, cost = 0.5))
        usage.record(UsageSamples.call(22, flash, cost = null, hour = 10))
        // 30 November: in the last 30 days, not in this month. 1 November: in neither.
        usage.record(UsageSamples.call(1, cost = 0.25).copy(id = "nov30", at = UsageSamples.now - 22L * DAY))
        usage.record(UsageSamples.call(1, cost = 2.0).copy(id = "nov1", at = UsageSamples.now - 51L * DAY))
        val vm = viewModel()

        fun total() = vm.state.value.report!!.summary.total
        assertThat(total().costUsd to total().unpriced).isEqualTo(0.5 to 1)
        vm.select(UsageRange.LAST_30_DAYS)
        assertThat(total().costUsd).isEqualTo(0.75)
        vm.select(UsageRange.ALL)
        assertThat(vm.state.value.range).isEqualTo(UsageRange.ALL)
        assertThat(total().costUsd).isEqualTo(2.75)

        models.saveModels(listOf(flash.copy(pricing = ModelPricing(1.0, 0.0))))
        assertThat(total().recordedUsd).isEqualTo(2.75)
        assertThat(total().estimatedUsd).isWithin(1e-12).of(0.006)
        assertThat(total().unpriced).isEqualTo(0)
    }

    @Test
    fun `days are those of the profile's time zone`() = runTest(dispatcher) {
        // 9:00 UTC is still the day before in Honolulu.
        usage.record(UsageSamples.call(1, cost = 0.5))
        val vm = viewModel()
        assertThat(vm.state.value.report!!.summary.total.calls).isEqualTo(1)
        profile.update { it.copy(timeZoneId = "Pacific/Honolulu") }
        assertThat(vm.state.value.report!!.summary.total.calls).isEqualTo(0)
        assertThat(vm.state.value.report!!.days.first).isEqualTo(LocalDate.of(2026, 12, 1))
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
