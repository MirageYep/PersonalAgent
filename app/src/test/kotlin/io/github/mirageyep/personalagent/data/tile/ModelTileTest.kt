package io.github.mirageyep.personalagent.data.tile

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModelTileTest {
    private val providers = MemProviders(testProvider(), testProvider("p2", "Google"))
    private val models =
        MemModels(
            testModel("claude", displayName = "Claude").copy(favorite = true),
            testModel("gemini", providerId = "p2", displayName = "Gemini").copy(favorite = true),
            testModel("haiku", displayName = "Haiku"),
            testModel("opus", displayName = "Opus").copy(favorite = true)
        )
    private val settings = MemSettings(AppSettings(activeModelRef = "claude"))
    private var asked = 0
    private val tile = tile(settings)

    private fun tile(settings: SettingsRepository) = ModelTile(providers, models, settings) { asked++ }

    private val default get() = settings.settings.value.activeModelRef

    @Test
    fun `shows the default model and its provider, or nothing when it cannot be used`() = runTest {
        assertThat(tile.look.first()).isEqualTo(TileLook("Claude", "Anthropic"))
        settings.update { it.copy(activeModelRef = "gemini") }
        assertThat(tile.look.first()).isEqualTo(TileLook("Gemini", "Google"))
        providers.saveProvider(testProvider("p2", "Google", enabled = false))
        assertThat(tile.look.first()).isEqualTo(TileLook())
        settings.update { it.copy(activeModelRef = "deleted") }
        assertThat(tile.look.first()).isEqualTo(TileLook())
        settings.update { it.copy(activeModelRef = null) }
        assertThat(tile.look.first()).isEqualTo(TileLook())
    }

    @Test
    fun `a tap makes the next favorite the default, as choosing it would`() = runTest {
        assertThat(tile.next()).isTrue()
        assertThat(settings.settings.value).isEqualTo(AppSettings(activeModelRef = "claude").withActiveModel("gemini"))
        tile.next()
        assertThat(default).isEqualTo("opus")
        tile.next()
        assertThat(default).isEqualTo("claude")
        // No favorite: the first one.
        settings.update { it.copy(activeModelRef = "haiku") }
        tile.next()
        assertThat(default).isEqualTo("claude")
    }

    @Test
    fun `without another favorite a tap changes nothing`() = runTest {
        listOf("gemini", "opus").forEach { models.deleteModel(it) }
        val before = settings.settings.value
        assertThat(tile.next()).isFalse()
        assertThat(settings.settings.value).isEqualTo(before)
        settings.update { it.copy(activeModelRef = null) }
        assertThat(tile.next()).isTrue()
        assertThat(default).isEqualTo("claude")
    }

    @Test
    fun `two quick taps move twice`() = runTest {
        // Reading takes a while, so the second tap comes before the first one has changed anything.
        val slow =
            object : SettingsRepository by settings {
                override val settings = this@ModelTileTest.settings.settings.onEach { delay(10) }
            }
        val tile = tile(slow)
        repeat(2) { launch { tile.next() } }
        advanceUntilIdle()
        assertThat(default).isEqualTo("opus")
    }

    @Test
    fun `Android is asked at the start and once for each new look`() = runTest {
        backgroundScope.launch { tile.watch() }
        runCurrent()
        assertThat(asked).isEqualTo(1)
        settings.update { it.copy(enterToSend = !it.enterToSend) }
        runCurrent()
        assertThat(asked).isEqualTo(1)
        tile.next()
        runCurrent()
        assertThat(asked).isEqualTo(2)
        models.saveModels(listOf(testModel("gemini", providerId = "p2", displayName = "Gemini 3")))
        runCurrent()
        assertThat(asked).isEqualTo(3)
    }
}
