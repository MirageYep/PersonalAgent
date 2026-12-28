package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor.Outcome
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier.State
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The helper model joins memories that repeat or contradict each other (PLAN §9.5.4). */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryTidyTest {
    private lateinit var w: ChatWorld

    private fun tidyTest(block: suspend TestScope.() -> Unit) = runTest {
        testScheduler.advanceTimeBy(100_000)
        w = ChatWorld(this) { currentTime }
        w.profile.update { UserProfile(language = "English", timeZoneId = "UTC") }
        w.settings.update { it.copy(memoryTidy = true) }
        block()
    }

    private fun answer(vararg operations: String) {
        w.gateway.completion = operations.joinToString(",", "{\"operations\":[", "]}")
    }

    private fun join(content: String, vararg ids: String) =
        """{"ids":[${ids.joinToString(",") { "\"$it\"" }}],"content":"$content"}"""

    private suspend fun save(vararg memories: Memory) = memories.forEach { w.memories.saveMemory(it) }

    private val texts get() = w.memories.active.map { it.content }

    private fun sent(call: Int = w.gateway.completed.lastIndex) =
        (w.gateway.completed[call].second.messages.single().parts.single() as LlmPart.Text).text

    private val until get() = w.settings.settings.value.memoryTidiedUntil

    @Test
    fun `duplicates and contradictions become one, and a second run costs nothing`() = tidyTest {
        save(
            testMemory("a", "User lives in Berlin", at = 1),
            testMemory("b", "User has a dog", at = 2),
            testMemory("c", "User's dog is called Rex", at = 3),
            testMemory("d", "User moved to Munich", at = 4)
        )
        answer(join("User moved to Munich", "k1", "k4"), join("User has a dog called Rex", "k2", "k3"))
        w.tidier.runNow()
        assertThat(w.tidier.state.value).isEqualTo(State.Running)
        w.tidier.runNow() // once is enough
        advanceUntilIdle()
        assertThat(w.tidier.state.value).isEqualTo(State.Done(changes = 2, waiting = 0, left = 0))
        assertThat(texts).containsExactly("User moved to Munich", "User has a dog called Rex")
        assertThat(w.gateway.completed).hasSize(1)
        assertThat(sent()).startsWith("""{"memories":[{"id":"k1","type":"FACT","content":"User lives in Berlin"""")
        assertThat(w.settings.settings.value.memoryTidiedAt).isEqualTo(100_000)

        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(w.tidier.state.value).isEqualTo(State.Done(0, 0, 0))
        assertThat(w.gateway.completed).hasSize(1)
    }

    @Test
    fun `only memories that may be sent go out`() = tidyTest {
        save(
            testMemory("a", "User likes tea", at = 1),
            testMemory("b", "User has asthma", at = 2).copy(sensitive = true),
            testMemory("c", "The password is hunter2secret", at = 3),
            testMemory("d", "User likes juice", at = 4, status = MemoryStatus.ARCHIVED),
            testMemory("e", "User likes milk", at = 5, status = MemoryStatus.PENDING),
            testMemory("f", "User likes green tea", at = 6)
        )
        answer()
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.DONE)
        for (secret in listOf("asthma", "hunter2", "juice", "milk")) assertThat(sent()).doesNotContain(secret)
        assertThat(sent()).contains("green tea")
    }

    @Test
    fun `what fails a check is dropped and the rest counts`() {
        val rule = testMemory("r", "Answer briefly", MemoryType.INSTRUCTION)
        val sent =
            listOf(
                testMemory("a", "User was born in 1990"),
                testMemory("b", "User turned 30 in Rome"),
                testMemory("c", "User likes tea"),
                testMemory("d", "User likes green tea"),
                rule
            ) + (1..5).map { testMemory("x$it", "User knows $it") }

        fun merges(vararg o: String) = MemoryTidier.merges(o.joinToString(",", "{\"operations\":[", "]}"), sent)
        val good = join("User likes tea, also green tea", "k3", "k4")
        assertThat(merges(good)).containsExactly(MemoryMerge(listOf("c", "d"), "User likes tea, also green tea"))
        val bad =
            listOf(
                join("User likes tea", "k3"),
                join("User likes tea", "k3", "k3"),
                join("User likes tea", "k3", "k99"),
                join("User knows a lot", "k1", "k6", "k7", "k8", "k9", "k10", "k2"),
                join("User was born in 1990 and turned 31", "k1", "k2"),
                join("User ${"x".repeat(200)}", "k1", "k2"),
                join("The password is hunter2secret", "k1", "k2"),
                join("Answer briefly, User likes tea", "k5", "k1"),
                """{"ids":["k1","k2"]}"""
            )
        assertThat(merges(*bad.toTypedArray(), good)).hasSize(1)
        assertThat(merges(good, join("User likes tea and Rome", "k4", "k2"))).hasSize(1)
        // Wrapped, and cut off in the middle.
        assertThat(MemoryTidier.merges("Sure:\n```json\n{\"operations\":[$good]}\n```", sent)).hasSize(1)
        assertThat(MemoryTidier.merges("{\"operations\":[$good,{\"ids\":[\"k1\",\"k", sent)).hasSize(1)
        assertThat(MemoryTidier.merges("I found nothing.", sent)).isEmpty()
    }

    @Test
    fun `with review on, or for what the user pinned, changes wait and are not proposed twice`() = tidyTest {
        save(testMemory("a", "User likes tea", at = 1, pinned = true), testMemory("b", "User likes green tea", at = 2))
        answer(join("User likes tea, also green tea", "k1", "k2"))
        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(w.tidier.state.value).isEqualTo(State.Done(changes = 0, waiting = 1, left = 0))
        assertThat(texts).containsExactly("User likes tea", "User likes green tea")

        save(testMemory("c", "User likes milk", at = 3), testMemory("d", "User likes warm milk", at = 4))
        w.settings.update { it.copy(memoryReviewMode = MemoryReviewMode.ASK) }
        answer(join("User likes milk, also warm", "k1", "k2"))
        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(sent()).doesNotContain("tea")
        assertThat(w.tidier.state.value).isEqualTo(State.Done(changes = 0, waiting = 1, left = 0))
    }

    @Test
    fun `a failure in the second call keeps the first one, and the next attempt goes on`() = tidyTest {
        for (i in 1..150) save(testMemory("m%03d".format(i), "Memory number$i about thing$i", at = i.toLong()))
        answer()
        w.gateway.onComplete = { if (w.gateway.completed.size == 2) throw LlmError.Network(NetKind.RESET) }
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.RETRY)
        assertThat(until).isEqualTo(60)
        w.gateway.onComplete = {}
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.DONE)
        assertThat(until).isEqualTo(150)
        assertThat(w.gateway.completed).hasSize(4)
        assertThat(sent(2)).contains("number61 ")
    }

    @Test
    fun `many memories take at most three calls, the rest is left for the next run`() = tidyTest {
        for (i in 1..200) save(testMemory("m%03d".format(i), "Memory number$i about thing$i", at = i.toLong()))
        answer()
        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(w.gateway.completed).hasSize(3)
        assertThat(w.tidier.state.value).isEqualTo(State.Done(0, 0, left = 20))
    }

    @Test
    fun `it fails for the user, and for a run by itself says whether to try again`() = tidyTest {
        save(testMemory("a", "User likes tea", at = 1), testMemory("b", "User likes green tea", at = 2))
        w.gateway.completion = null // a server error
        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(w.tidier.state.value).isEqualTo(State.Failed)
        assertThat(until).isNull()
        w.gateway.onComplete = { awaitCancellation() }
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.RETRY)
        assertThat(currentTime).isEqualTo(100_000 + MemoryTidier.LIMIT_MS)
        w.settings.update { it.copy(activeModelRef = null) }
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.FAILED)
    }

    @Test
    fun `the weekly run comes after a chat, when it is time and something changed`() = tidyTest {
        suspend fun plans(): Boolean {
            val before = w.scheduler.tidying
            w.tidier.afterLearning()
            return w.scheduler.tidying > before
        }
        assertThat(plans()).isFalse() // nothing to compare
        save(testMemory("a", "User likes tea", at = 1), testMemory("b", "User likes green tea", at = 2))
        assertThat(plans()).isTrue()
        answer()
        w.tidier.run("run")
        testScheduler.advanceTimeBy(MemoryTidier.WEEK_MS - 1)
        save(testMemory("c", "User likes milk", at = 3))
        assertThat(plans()).isFalse()
        testScheduler.advanceTimeBy(1)
        assertThat(plans()).isTrue()
        w.settings.update { it.copy(memoryTidy = false) }
        assertThat(plans()).isFalse()
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.SKIPPED)
        w.settings.update { it.copy(memoryTidy = true, memoryEnabled = false) }
        assertThat(plans()).isFalse()
        w.settings.update { it.copy(memoryEnabled = true) }
        w.memories.deleteMemory("c")
        assertThat(plans()).isFalse() // nothing new since
    }

    @Test
    fun `a run that failed for good waits a week, too`() = tidyTest {
        save(testMemory("a", "User likes tea", at = 1), testMemory("b", "User likes green tea", at = 2))
        w.settings.update { it.copy(activeModelRef = null) }
        assertThat(w.tidier.run("run")).isEqualTo(Outcome.FAILED)
        w.tidier.afterLearning()
        assertThat(w.scheduler.tidying).isEqualTo(0)
    }

    @Test
    fun `Forget everything during a run brings nothing back`() = tidyTest {
        save(testMemory("a", "User likes tea", at = 1), testMemory("b", "User likes green tea", at = 2))
        answer(join("User likes tea, also green tea", "k1", "k2"))
        w.gateway.onComplete = { w.manager.forgetEverything() }
        w.tidier.run("run")
        assertThat(w.memories.rows.value).isEmpty()
    }

    @Test
    fun `it works also when Android does not keep the network`() = tidyTest {
        save(testMemory("a", "User likes tea", at = 1), testMemory("b", "User likes tea a lot", at = 2))
        answer(join("User likes tea a lot", "k1", "k2"))
        w.work.allowed = false
        w.tidier.runNow()
        advanceUntilIdle()
        assertThat(texts).containsExactly("User likes tea a lot")
    }

    @Test
    fun `the instructions`() {
        val text = MemoryTidier.system("English")
        assertThat(text).startsWith(MemoryTidier.SYSTEM_START)
        assertThat(text.lines()).hasSize(8)
        assertThat(text).contains("in English, at most 200 characters")
        assertThat(text).endsWith("""{"operations":[{"ids":["k3","k7"],"content":"..."}]}""")
    }
}
