package io.github.mirageyep.personalagent.feature.threads

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.SearchRepository
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val asked = mutableListOf<List<String>>()
    private var hits = listOf(MessageHit("c1", "m1", "Trip", false, "The **long run**", 7))
    private val search =
        object : SearchRepository {
            override suspend fun chats(query: SearchQuery): List<Conversation> =
                listOf(testConversation("c1", 5).copy(title = "Long trip"), testConversation("c2", 4))

            override suspend fun messages(query: SearchQuery, limit: Int): List<MessageHit> {
                asked += query.parts
                return hits.take(limit)
            }
        }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Setup(val world: ChatWorld, val vm: ThreadsViewModel)

    private fun TestScope.setup(): Setup {
        val w = ChatWorld(backgroundScope) { 1 }
        val vm = ThreadsViewModel(w.conversations, w.threads, w.journal, search, w.notes, { 1 }, dispatcher)
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return Setup(w, vm)
    }

    @Test
    fun `a search waits for a pause, and the newer query wins`() = runTest(dispatcher) {
        val vm = setup().vm
        vm.search("lo")
        advanceTimeBy(150)
        vm.search("long")
        advanceTimeBy(199)
        assertThat(asked).isEmpty()
        advanceTimeBy(2)
        assertThat(asked).containsExactly(listOf("long"))
        val found = vm.state.value.results!!
        assertThat(found.typed).isEqualTo("long")
        assertThat(found.threads.first().marks).containsExactly(0..3)
        assertThat(found.messages.single().excerpt.run { matches.map { text.substring(it) } }).containsExactly("long")

        // Until the next one is there, the old results keep their own marks.
        vm.search("long r")
        runCurrent()
        assertThat(vm.state.value.results).isEqualTo(found)
        vm.search(" \" ")
        runCurrent()
        assertThat(vm.state.value.results).isNull()
    }

    @Test
    fun `notes are found too, and a chat that waits to be deleted is not`() = runTest(dispatcher) {
        val s = setup()
        s.world.notes.save(Note("n1", "Long list", "Milk", createdAt = 1, updatedAt = 3))
        s.world.conversations.saveConversation(testConversation("c1", 5))
        s.vm.delete("c1", undoMs = 10_000)
        s.vm.search("long")
        advanceTimeBy(300)
        val found = s.vm.state.value.results!!
        assertThat(found.threads.map { it.thread.id }).containsExactly("c2")
        assertThat(found.messages).isEmpty()
        assertThat(
            found.notes.single().run {
                Triple(id, marks, excerpt.text)
            }
        ).isEqualTo(Triple("n1", listOf(0..3), "Milk"))
        assertThat(found.more).isFalse()
    }

    @Test
    fun `more than a hundred messages are said to be more`() = runTest(dispatcher) {
        hits = List(150) { hits[0].copy(messageId = "m$it") }
        val vm = setup().vm
        vm.search("run")
        advanceTimeBy(300)
        assertThat(vm.state.value.results!!.messages).hasSize(100)
        assertThat(vm.state.value.results!!.more).isTrue()
    }
}
