package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Several memories become one, and everything that can happen to them afterwards (PLAN §9.5.4). */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryMergeTest {
    private lateinit var w: ChatWorld

    private fun memoryTest(block: suspend TestScope.() -> Unit) = runTest {
        testScheduler.advanceTimeBy(1_000)
        w = ChatWorld(this) { currentTime }
        block()
    }

    private val texts get() = w.memories.active.map { it.content }

    private suspend fun save(vararg memories: Memory) = memories.forEach { w.memories.saveMemory(it) }

    private suspend fun merge(
        content: String,
        vararg ids: String,
        mode: MemoryReviewMode = MemoryReviewMode.AUTO,
        run: String = "run"
    ) = w.manager.merge(listOf(MemoryMerge(ids.toList(), content)), w.memories.active, mode, run)

    private suspend fun two() = save(
        testMemory("a", "User has a dog", at = 10).copy(importance = 5, useCount = 7),
        testMemory("b", "User's dog is called Rex", at = 20)
    )

    private suspend fun TestScope.learn(op: String) {
        val id = w.coordinator.startConversation("Something about me")
        w.gateway.completion = """{"operations":[$op]}"""
        advanceUntilIdle()
        w.extractor.run(id)
    }

    @Test
    fun `a new statement takes the place of the old ones and looks no newer`() = memoryTest {
        two()
        assertThat(merge("User has a dog called Rex", "a", "b")).isEqualTo(Merged(applied = 1))
        val m = w.memories.active.single()
        assertThat(listOf(m.content, m.importance, m.useCount, m.createdAt, m.updatedAt))
            .containsExactly("User has a dog called Rex", 5, 7, 10L, 20L).inOrder()
        for (id in listOf("a", "b")) {
            val old = w.memories.getMemory(id)!!
            assertThat(old.status to old.supersededById).isEqualTo(MemoryStatus.ARCHIVED to m.id)
        }
        assertThat(w.memories.events.value.map { it.runId to it.conversationId }.distinct())
            .containsExactly("run" to null)
    }

    @Test
    fun `a statement that is there stays as it is`() = memoryTest {
        save(testMemory("a", "User lives in Berlin", at = 10), testMemory("b", "User lives in Munich", at = 20))
        assertThat(merge("User lives in Munich.", "a", "b")).isEqualTo(Merged(applied = 1))
        assertThat(w.memories.active).containsExactly(testMemory("b", "User lives in Munich", at = 20))
        assertThat(w.memories.getMemory("a")!!.supersededById).isEqualTo("b")
        assertThat(w.manager.undoRun("run")).isEqualTo(0)
        assertThat(texts).containsExactly("User lives in Berlin", "User lives in Munich")
        assertThat(w.memories.takenBack()).containsExactly("a")
    }

    @Test
    fun `with review on, everything stays until Keep`() = memoryTest {
        two()
        assertThat(merge("User has a dog called Rex", "a", "b", mode = MemoryReviewMode.ASK))
            .isEqualTo(Merged(waiting = 1))
        val proposal = w.memories.rows.value.values.single { it.status == MemoryStatus.PENDING }
        assertThat(w.memories.active.map { it.supersededById }).containsExactly(proposal.id, proposal.id)
        w.manager.approve(proposal.id)
        assertThat(texts).containsExactly("User has a dog called Rex")
        assertThat(w.manager.undoRun("run")).isEqualTo(0)
        assertThat(w.memories.active.map { it.id to it.updatedAt }).containsExactly("a" to 10L, "b" to 20L)
        assertThat(w.memories.rows.value).hasSize(2)
    }

    @Test
    fun `protected memories wait for a review also when it is off`() = memoryTest {
        val rule = testMemory("a", "Answer User briefly", at = 1).copy(type = MemoryType.INSTRUCTION)
        val typed = testMemory("a", "User likes tea").copy(source = MemorySource.USER)
        for (old in listOf(rule, testMemory("a", "User likes tea", pinned = true), typed)) {
            w.memories.deleteAll()
            save(old, testMemory("b", "User likes green tea", at = 20))
            assertThat(merge("User likes tea, mostly green", "a", "b")).isEqualTo(Merged(waiting = 1))
            val proposal = w.memories.rows.value.values.single { it.status == MemoryStatus.PENDING }
            w.manager.approve(proposal.id)
            val kept = w.memories.active.single()
            assertThat(kept.pinned to kept.source).isEqualTo(old.pinned to old.source)
        }
        // One that stays is not touched, so nobody has to be asked.
        w.memories.deleteAll()
        save(typed, testMemory("b", "User likes tea", at = 20))
        assertThat(merge("User likes tea", "a", "b")).isEqualTo(Merged(applied = 1))
        assertThat(w.memories.active.single().id).isEqualTo("a")
    }

    @Test
    fun `after a review, a statement that is there stays and the copy goes`() = memoryTest {
        save(testMemory("a", "User lives in Berlin", pinned = true), testMemory("b", "User lives in Munich", at = 20))
        merge("User lives in Munich", "a", "b")
        val proposal = w.memories.rows.value.values.single { it.status == MemoryStatus.PENDING }
        w.manager.approve(proposal.id)
        val kept = w.memories.active.single()
        assertThat(Triple(kept.id, kept.pinned, kept.supersededById)).isEqualTo(Triple("b", true, null))
        assertThat(w.memories.getMemory("a")!!.supersededById).isEqualTo("b")
        assertThat(w.memories.getMemory(proposal.id)).isNull()
    }

    @Test
    fun `what is discarded is left alone until it changes`() = memoryTest {
        two()
        merge("User has a dog called Rex", "a", "b", mode = MemoryReviewMode.ASK)
        val proposal = w.memories.rows.value.values.single { it.status == MemoryStatus.PENDING }
        w.manager.reject(proposal.id)
        assertThat(w.memories.active.map { it.supersededById }).containsExactly(null, null)
        assertThat(w.memories.takenBack()).containsExactly("a", "b")
        assertThat(merge("User has a dog called Rex", "a", "b")).isEqualTo(Merged())
        w.manager.edit("a", "User has two dogs", MemoryType.FACT)
        assertThat(w.memories.takenBack()).containsExactly("b")
    }

    @Test
    fun `nothing is joined that changed since it was sent, or that is known in other ways`() = memoryTest {
        two()
        val sent = w.memories.active
        suspend fun joined(content: String, vararg ids: String) =
            w.manager.merge(listOf(MemoryMerge(ids.toList(), content)), sent, MemoryReviewMode.AUTO, "run")
        assertThat(joined("User has a dog", "a")).isEqualTo(Merged())
        assertThat(joined("User has a dog", "a", "gone")).isEqualTo(Merged())
        save(testMemory("c", "User has a dog called Rex").copy(status = MemoryStatus.REJECTED))
        assertThat(joined("User has a dog called Rex", "a", "b")).isEqualTo(Merged())
        w.memories.markUsed(listOf("a"), 5) // no change
        w.manager.edit("b", "User's dog is called Max", MemoryType.FACT)
        assertThat(joined("User's dog is Rex", "a", "b")).isEqualTo(Merged())
        assertThat(texts).containsExactly("User has a dog", "User's dog is called Max")
    }

    @Test
    fun `a run is undone, except where the user changed something since`() = memoryTest {
        two()
        save(testMemory("c", "User runs", at = 1), testMemory("d", "User runs on Sundays", at = 2))
        merge("User has a dog called Rex", "a", "b")
        merge("User goes running on Sundays", "c", "d")
        val dog = w.memories.active.single { "dog" in it.content }
        assertThat(w.manager.changesOf("run").map { it.replaced.size to it.written })
            .containsExactly(2 to true, 2 to true)
        w.manager.setPinned(dog.id, true)
        assertThat(w.manager.undoRun("run")).isEqualTo(1)
        assertThat(texts).containsExactly("User has a dog called Rex", "User runs", "User runs on Sundays")
        w.manager.setPinned(dog.id, false)
        assertThat(w.manager.undoRun("run", dog.id)).isEqualTo(0)
        assertThat(
            texts
        ).containsExactly("User has a dog", "User's dog is called Rex", "User runs", "User runs on Sundays")
        assertThat(w.manager.undoRun("run")).isEqualTo(0)
    }

    @Test
    fun `a change drops the proposal that waits for it`() = memoryTest {
        val changes = listOf<suspend () -> Unit>(
            { w.manager.edit("a", "User has three dogs", MemoryType.FACT) },
            { w.manager.setArchived("a", true) },
            { w.manager.delete("a") },
            { learn("""{"op":"DELETE","id":"k1"}""") }
        )
        for (change in changes) {
            w.memories.deleteAll()
            two()
            merge("User has a dog called Rex", "a", "b", mode = MemoryReviewMode.ASK)
            change()
            assertThat(w.memories.rows.value.values.filter { it.status == MemoryStatus.PENDING }).isEmpty()
            assertThat(w.memories.rows.value.values.mapNotNull { it.supersededById }).isEmpty()
        }
    }

    @Test
    fun `deleting a memory deletes what it replaced, and Undo brings all of it back`() = memoryTest {
        two()
        save(testMemory("c", "User walks a lot", at = 30))
        merge("User has a dog called Rex", "a", "b")
        val first = w.memories.active.single { "Rex" in it.content }.id
        merge("User walks a dog called Rex a lot", first, "c", run = "later")
        val before = w.memories.rows.value
        val events = w.memories.events.value
        val deleted = w.manager.delete(w.memories.active.single().id)!!
        assertThat(w.memories.rows.value).isEmpty()
        w.manager.restore(deleted)
        assertThat(w.memories.rows.value).isEqualTo(before)
        assertThat(w.memories.events.value).containsExactlyElementsIn(events)
        assertThat(w.manager.undoRun("later")).isEqualTo(0)
        assertThat(w.manager.undoRun("run")).isEqualTo(0)
        assertThat(texts).containsExactly("User has a dog", "User's dog is called Rex", "User walks a lot")
    }

    @Test
    fun `used again, an archived memory stands for itself and is left alone`() = memoryTest {
        save(testMemory("a", "User lives in Berlin", at = 10), testMemory("b", "User lives in Munich", at = 20))
        merge("User lives in Munich", "a", "b")
        w.manager.setArchived("a", false)
        assertThat(w.memories.getMemory("a")!!.supersededById).isNull()
        assertThat(w.memories.takenBack()).containsExactly("a")
        w.manager.delete("b")
        assertThat(texts).containsExactly("User lives in Berlin")
    }

    @Test
    fun `an answer about memories that were just joined`() = memoryTest {
        save(testMemory("a", "User has a dog", at = 10), testMemory("b", "User's dog is called Rex", at = 20))
        merge("User has a dog called Rex", "a", "b")
        val joined = w.memories.active.single()
        suspend fun apply(op: MemoryOp) = w.manager.apply(listOf(op), MemoryReviewMode.AUTO, "chat")
        assertThat(apply(MemoryOp.Update("a", "User has two dogs"))).isEqualTo(1)
        assertThat(texts).containsExactly("User has a dog called Rex", "User has two dogs")
        assertThat(apply(MemoryOp.Delete("b"))).isEqualTo(1)
        assertThat(w.memories.getMemory(joined.id)!!.status).isEqualTo(MemoryStatus.ARCHIVED)
        assertThat(texts).containsExactly("User has two dogs")
    }

    @Test
    fun `what gave way can be learned again, what was archived cannot`() = memoryTest {
        save(testMemory("a", "User lives in Berlin", at = 10), testMemory("b", "User lives in Munich", at = 20))
        save(testMemory("c", "User smokes").copy(status = MemoryStatus.ARCHIVED))
        merge("User lives in Munich", "a", "b")
        suspend fun add(content: String) =
            w.manager.apply(listOf(MemoryOp.Add(MemoryType.FACT, content, 3)), MemoryReviewMode.AUTO, "chat")
        assertThat(add("User lives in Berlin")).isEqualTo(1)
        assertThat(add("User smokes")).isEqualTo(0)
        val again = w.manager.propose("User smokes", MemoryType.FACT, MemoryReviewMode.AUTO, "chat", null)
        assertThat(again).isInstanceOf(MemoryManager.Proposal.Forgotten::class.java)
    }

    @Test
    fun `an open chat goes on with the memory that counts now`() = memoryTest {
        two()
        val id = w.coordinator.startConversation("Hello")
        advanceUntilIdle()
        merge("User has a dog called Rex", "a", "b")
        w.coordinator.send(id, "And now?")
        advanceUntilIdle()
        val request: ChatRequest = w.gateway.streamed.last().second
        assertThat(request.system).contains("User has a dog called Rex")
        assertThat(request.system).doesNotContain("User's dog is called Rex")
        val all = request.system.orEmpty() + request.messages.flatMap { it.parts }.filterIsInstance<LlmPart.Text>()
        assertThat(all.split("called Rex")).hasSize(2)
    }

    @Test
    fun `only edits by the user make a memory theirs`() = memoryTest {
        save(testMemory("a", "User likes tea"))
        w.manager.edit("a", "User likes tea", MemoryType.PREFERENCE)
        assertThat(w.memories.getMemory("a")!!.source).isEqualTo(MemorySource.USER)
        assertThat(w.memories.eventsFor("a").single().action).isEqualTo(MemoryAction.UPDATED)
    }
}
