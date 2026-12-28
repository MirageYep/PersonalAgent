package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Memories found by meaning, with a fake model that knows a few themes (PLAN §9.5.4). */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryVectorsTest {
    private lateinit var w: ChatWorld

    private val themes =
        listOf(
            listOf("cook", "vegetarian", "dinner"),
            listOf("kids", "daughters"),
            listOf("meetings", "team"),
            listOf("train", "parents")
        )

    private fun vector(text: String) = FloatArray(64).also { v ->
        v[63] = 0.5f // what all texts share
        themes.forEachIndexed { i, words -> if (words.any { it in text.lowercase() }) v[i] = 1f }
    }

    private fun vectorsTest(block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this) { currentTime }
        w.gateway.embedding = { _, text -> vector(text) }
        w.memories.saveMemory(testMemory("food", "User eats vegetarian", importance = 2, at = 1))
        for (i in 1..6) w.memories.saveMemory(testMemory("other$i", "User owns bicycle number $i", at = 2L + i))
        // Room for about two of them.
        w.settings.update {
            it.copy(memoryBudgetTokens = 2 * MemoryRanker.tokens(testMemory("x", "User owns bicycle number 1")))
        }
        block()
    }

    private suspend fun choose() = w.vectors.choose("p1", "test-embedding")

    private suspend fun ready() {
        assertThat(choose()).isEqualTo(MeaningTest.Ok)
        w.vectors.prepare()
        w.gateway.embedded.clear()
    }

    private suspend fun TestScope.ask(text: String): String {
        val id = w.coordinator.startConversation(text)
        advanceUntilIdle()
        return id
    }

    private val system get() = w.gateway.streamed.last().second.system.orEmpty()
    private val embedded get() = w.gateway.embedded.flatMap { it.texts }
    private val choice get() = w.settings.settings.value.meaning

    @Test
    fun `a first question finds a memory that uses other words`() = vectorsTest {
        ask("What could I cook tonight?")
        assertThat(system).doesNotContain("vegetarian")
        assertThat(embedded).isEmpty()

        ready()
        ask("What could I cook tonight?")
        assertThat(system).contains("vegetarian")
        assertThat(embedded).containsExactly("What could I cook tonight?")
        assertThat(w.gateway.embedded.single().question).isTrue()
    }

    @Test
    fun `later questions, incognito chats and chats with room for all send nothing`() = vectorsTest {
        ready()
        val id = ask("What could I cook tonight?")
        w.gateway.embedded.clear()
        w.coordinator.send(id, "And for the kids?")
        advanceUntilIdle()
        w.coordinator.startConversation("Dinner in secret", incognito = true)
        advanceUntilIdle()
        w.settings.update { it.copy(memoryBudgetTokens = 4_000) }
        ask("What could I cook tomorrow?")
        assertThat(system).contains("vegetarian")
        assertThat(embedded).isEmpty()
    }

    @Test
    fun `sensitive memories and secrets never go out`() = vectorsTest {
        w.memories.saveMemory(testMemory("health", "User takes pills").copy(sensitive = true))
        assertThat(choose()).isEqualTo(MeaningTest.Ok)
        w.gateway.embedded.clear()
        w.vectors.prepare()
        assertThat(embedded).hasSize(7)
        assertThat(embedded).doesNotContain("User takes pills")
        assertThat(w.vectors.progress.first()!!.let { it.ready to it.total }).isEqualTo(7 to 7)
        w.gateway.embedded.clear()
        ask("Cook with my key sk-test-0123456789abcdefghij please")
        assertThat(embedded.single()).doesNotContain("sk-test-0123456789")
    }

    @Test
    fun `a slow answer is not waited for, and Retry uses it`() = vectorsTest {
        ready()
        w.gateway.embedding = { _, text ->
            delay(5_000)
            vector(text)
        }
        val memories = w.memories.active.toList()
        val before = currentTime
        assertThat(w.vectors.meaning("What could I cook tonight?", memories)).isNull()
        assertThat(currentTime - before).isEqualTo(MemoryVectors.WAIT_MS)
        advanceUntilIdle()
        val meaning = w.vectors.meaning("What could I cook tonight?", memories)!!
        assertThat(meaning.getValue("food")).isGreaterThan(0.9)
        assertThat(meaning.getValue("other1")).isLessThan(0.2)
        assertThat(w.gateway.embedded).hasSize(1)
    }

    @Test
    fun `an error leaves the words, and the next question asks again`() = vectorsTest {
        ready()
        w.gateway.embedding = { _, _ -> throw LlmError.ServerError(ErrorDetails(500)) }
        ask("What could I cook tonight?")
        assertThat(system).contains("bicycle")
        w.gateway.embedding = { _, text -> vector(text) }
        ask("What could I cook tonight?")
        assertThat(system).contains("vegetarian")
    }

    @Test
    fun `a model that is not fit changes nothing`() = vectorsTest {
        ready()
        val before = choice
        val rows = w.vectorRows.rows.value
        w.gateway.embedding = { _, _ -> FloatArray(64) { 0.125f } }
        assertThat(w.vectors.choose("p1", "weak")).isEqualTo(MeaningTest.Weak)
        val error = LlmError.NotFound(ErrorDetails(404))
        w.gateway.embedding = { _, _ -> throw error }
        assertThat(w.vectors.choose("p1", "chat-model")).isEqualTo(MeaningTest.Failed(error))
        assertThat(choice).isEqualTo(before)
        assertThat(w.vectorRows.rows.value).isEqualTo(rows)
    }

    @Test
    fun `a relay that refuses to shorten vectors is asked without it`() = vectorsTest {
        w.gateway.embedding = { request, text ->
            if (request.dimensions != null) throw LlmError.InvalidRequest(ErrorDetails(400))
            vector(text)
        }
        assertThat(w.vectors.choose("p1", " text-embedding-3-small ")).isEqualTo(MeaningTest.Ok)
        assertThat(w.gateway.embedded.map { it.dimensions }).containsExactly(768, null, null).inOrder()
        assertThat(choice!!.modelId).isEqualTo("text-embedding-3-small")
        assertThat(choice!!.dimensions).isNull()
        assertThat(choice!!.near).isGreaterThan(choice!!.far)
    }

    @Test
    fun `what changes while it is prepared is not stored`() = vectorsTest {
        assertThat(choose()).isEqualTo(MeaningTest.Ok)
        w.gateway.embedding = { _, text ->
            w.memories.deleteMemory("other1")
            w.memories.saveMemory(testMemory("other2", "User sold a bicycle"))
            vector(text)
        }
        w.vectors.prepare()
        val space = choice!!.space
        assertThat(w.vectorRows.load(space).map { it.memoryId })
            .containsExactly("food", "other3", "other4", "other5", "other6")

        w.gateway.embedding = { _, text ->
            w.vectors.turnOff()
            vector(text)
        }
        w.vectors.prepare()
        assertThat(w.vectorRows.rows.value).isEmpty()
        assertThat(choice).isNull()
    }

    @Test
    fun `memories are prepared a little after they change, and errors are not repeated`() = vectorsTest {
        assertThat(choose()).isEqualTo(MeaningTest.Ok)
        w.gateway.embedded.clear()
        backgroundScope.launch { w.vectors.watch() }
        advanceTimeBy(4_000)
        assertThat(embedded).isEmpty()
        advanceTimeBy(2_000)
        assertThat(embedded).hasSize(7)

        w.gateway.embedded.clear()
        w.gateway.embedding = { _, _ -> throw LlmError.ServerError(ErrorDetails(500)) }
        w.memories.saveMemory(testMemory("new", "User has two daughters"))
        advanceTimeBy(600_000)
        assertThat(embedded).containsExactly("User has two daughters")
        w.gateway.embedding = { _, text -> vector(text) }
        w.memories.saveMemory(testMemory("new2", "User leads a team"))
        advanceTimeBy(6_000)
        assertThat(w.vectors.progress.first()!!.let { it.ready to it.total }).isEqualTo(9 to 9)
    }

    @Test
    fun `a provider with another address is not asked`() = vectorsTest {
        ready()
        val p = w.providers.getProvider("p1")!!
        w.providers.saveProvider(p.copy(baseUrl = "https://relay.example.com"))
        ask("What could I cook tonight?")
        w.vectors.prepare()
        assertThat(embedded).isEmpty()
        assertThat(w.vectors.progress.first()!!.gone).isTrue()
    }

    @Test
    fun `the test wants a distance and allows one mistake`() {
        fun v(vararg x: Float) = FloatArray(64).also { x.copyInto(it) }
        val axes = listOf(v(1f), v(0f, 1f), v(0f, 0f, 1f), v(0f, 0f, 0f, 1f))
        assertThat(MeaningCheck.measure(axes, axes)).isEqualTo(MeaningCheck.Scale(1.0, 0.0))
        val oneWrong = listOf(v(0f, 0f, 0f, 0f, 1f), axes[1], axes[2], axes[3])
        assertThat(MeaningCheck.measure(axes, oneWrong)).isNotNull()
        assertThat(MeaningCheck.measure(axes, listOf(axes[1], axes[0], axes[2], axes[3]))).isNull()
        assertThat(MeaningCheck.measure(axes, List(4) { axes[0] })).isNull()
        val short = List(4) { floatArrayOf(1f, 0f) }
        assertThat(MeaningCheck.measure(short, short)).isNull()
        assertThat(MeaningCheck.measure(axes, axes.drop(1))).isNull()
        assertThat(MeaningCheck.pairs(chinese = true)).hasSize(MeaningCheck.pairs(chinese = false).size)
    }
}
