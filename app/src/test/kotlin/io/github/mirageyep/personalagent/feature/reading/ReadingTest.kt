package io.github.mirageyep.personalagent.feature.reading

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.FakeSpeaker
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingTest {
    private val dispatcher = StandardTestDispatcher()
    private val speaker = FakeSpeaker(possible = true)
    private val vm by lazy { ReadingViewModel(speaker) }
    private val state get() = vm.state.value

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: TestScope.() -> Unit) = runTest(dispatcher) {
        vm
        runCurrent()
        block()
    }

    @Test
    fun `it reads what a person would read, until the page goes`() = test {
        assertThat(state.possible).isTrue()
        vm.read("a", "One. Two.\n```\nx\n```", "Code.")
        runCurrent()
        assertThat(state.id).isEqualTo("a")
        assertThat(speaker.pieces.map { it.text }).containsExactly("One.", "Two.", "Code.").inOrder()
        vm.stop()
        runCurrent()
        assertThat(state.id).isNull()

        vm.read("b", "Three.", "Code.")
        ViewModelStore().apply { put("reader", vm) }.clear()
        assertThat(speaker.closed).isTrue()
    }

    @Test
    fun `an answer that is not shown any more is not read`() = test {
        vm.read("a", "One.", "Code.")
        runCurrent()
        vm.onShown(setOf("a", "b"))
        runCurrent()
        assertThat(state.id).isEqualTo("a")
        vm.onShown(setOf("b"))
        runCurrent()
        assertThat(state.id).isNull()
    }

    @Test
    fun `a voice app may come or go`() = test {
        speaker.possible = false
        vm.refresh()
        runCurrent()
        assertThat(state.possible).isFalse()
    }

    @Test
    fun `Chinese has one name, however a voice writes it`() {
        val names = listOf("zh-CN", "cmn-Hans-CN", "zh_CN", "zh-Hans-CN").map { languageName(it, Locale.ENGLISH) }
        assertThat(names.toSet()).containsExactly("Chinese (China)")
        assertThat(languageName("zh-Hant-TW", Locale.ENGLISH)).isEqualTo("Chinese (Taiwan)")
        assertThat(languageName("sr-Latn-RS", Locale.ENGLISH)).contains("Latin")
        assertThat(languageName("en-GB", Locale.ENGLISH)).isEqualTo("English (United Kingdom)")
    }
}
