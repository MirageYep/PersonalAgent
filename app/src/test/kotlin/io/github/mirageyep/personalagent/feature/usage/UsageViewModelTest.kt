package io.github.mirageyep.personalagent.feature.usage

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.usage.UsageCsv
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.UsageSamples
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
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

    private fun TestScope.viewModel(saved: SavedStateHandle = SavedStateHandle()): UsageViewModel {
        val providers = MemProviders(*UsageSamples.providers.toTypedArray())
        val vm =
            UsageViewModel(usage, models, providers, profile, Clock { UsageSamples.now }, saved, dispatcher, dispatcher)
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
        assertThat(vm.state.value.pricesUpdatedAt).isNull()
        models.saveModels(listOf(flash.copy(pricingUpdatedAt = 7)))
        assertThat(vm.state.value.pricesUpdatedAt).isEqualTo(7)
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

    @Test
    fun `an export has every call of the chosen range once, in order`() = runTest(dispatcher) {
        // More than two pages, some at the same moment, and some outside of the range.
        repeat(2_500) { i ->
            val call = UsageSamples.call(1 + i % 20, cost = i.toDouble())
            usage.record(call.copy(id = "c%04d".format(i), at = call.at + i / 7 * 1_000L))
        }
        usage.record(UsageSamples.call(1, cost = 9_999.0).copy(id = "old", at = UsageSamples.now - 40L * DAY))
        val vm = viewModel()
        val file = CloseableOutput()
        vm.exported.test {
            vm.export { file }
            assertThat(awaitItem()).isTrue()
        }
        assertThat(file.closed).isTrue()
        val lines = file.toString(Charsets.UTF_8.name()).split("\r\n")
        assertThat(lines.first() + "\r\n").isEqualTo(UsageCsv.header)
        assertThat(lines.last()).isEmpty()
        val calls = lines.drop(1).dropLast(1).map { it.split(",") }
        assertThat(calls.map { it[11].toInt() }.toSet()).isEqualTo((0 until 2_500).toSet())
        assertThat(calls).hasSize(2_500)
        assertThat(calls.map { it[0] }).isInOrder()
        assertThat(vm.state.value.exporting).isFalse()
    }

    @Test
    fun `an export of a period without calls has only the names of the columns`() = runTest(dispatcher) {
        usage.record(UsageSamples.call(1, cost = 2.0).copy(id = "old", at = UsageSamples.now - 90L * DAY))
        val vm = viewModel()
        val file = CloseableOutput()
        vm.exported.test {
            vm.export { file }
            assertThat(awaitItem()).isTrue()
        }
        assertThat(file.toString(Charsets.UTF_8.name())).isEqualTo(UsageCsv.header)
        assertThat(file.closed).isTrue()
    }

    @Test
    fun `an export that fails says so, and the next one can start`() = runTest(dispatcher) {
        usage.record(UsageSamples.call(22, cost = 0.5))
        val vm = viewModel()
        vm.exported.test {
            vm.export { null }
            assertThat(awaitItem()).isFalse()
            vm.export { throw SecurityException("no access") }
            assertThat(awaitItem()).isFalse()
            val full =
                object : OutputStream() {
                    override fun write(b: Int) = throw IOException("disk full")
                }
            vm.export { full }
            assertThat(awaitItem()).isFalse()
            assertThat(vm.state.value.exporting).isFalse()
            vm.export { ByteArrayOutputStream() }
            assertThat(awaitItem()).isTrue()
        }
    }

    @Test
    fun `the chosen range survives when the app was closed behind the file picker`() = runTest(dispatcher) {
        usage.record(UsageSamples.call(22, cost = 0.5))
        usage.record(UsageSamples.call(1, cost = 2.0).copy(id = "old", at = UsageSamples.now - 90L * DAY))
        val saved = SavedStateHandle()
        viewModel(saved).select(UsageRange.ALL)
        // The picker's answer reaches the new page before it has loaded anything.
        val providers = MemProviders(*UsageSamples.providers.toTypedArray())
        val again =
            UsageViewModel(usage, models, providers, profile, { UsageSamples.now }, saved, dispatcher, dispatcher)
        val file = ByteArrayOutputStream()
        again.exported.test {
            again.export { file }
            assertThat(awaitItem()).isTrue()
        }
        assertThat(file.toString(Charsets.UTF_8.name()).trim().lines()).hasSize(3)
    }

    private class CloseableOutput : ByteArrayOutputStream() {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
