package io.github.mirageyep.personalagent.domain.threads

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadActionsTest {
    private lateinit var world: ChatWorld
    private val conversations get() = world.conversations
    private val store get() = world.store

    private fun TestScope.setUp(): Pair<GenerationCoordinator, ThreadActions> {
        world = ChatWorld(this) { currentTime }
        return world.coordinator to world.threads
    }

    @Test
    fun `deleting hides at once, can be undone, and then removes messages and images`() = runTest {
        val (coordinator, actions) = setUp()
        val keep = coordinator.startConversation("Keep me")
        val drop = coordinator.startConversation("Drop me", listOf(Attachment("a.jpg", "image/jpeg", 1, 1)))
        advanceUntilIdle()

        actions.delete(drop)
        runCurrent()
        assertThat(actions.observe().first().map { it.id }).containsExactly(keep)
        assertThat(conversations.getConversation(drop)).isNotNull()
        actions.undoDelete(drop)
        advanceTimeBy(ThreadActions.UNDO_MS * 2)
        assertThat(actions.observe().first().map { it.id }).containsExactly(keep, drop)

        actions.delete(drop)
        actions.delete(drop) // twice is harmless
        advanceTimeBy(ThreadActions.UNDO_MS + 1)
        assertThat(conversations.getConversation(drop)).isNull()
        assertThat(conversations.messagesOf(drop)).isEmpty()
        assertThat(store.deleted).containsExactly("a.jpg")
        assertThat(actions.isPending(drop)).isFalse()
        actions.undoDelete(drop) // too late, nothing happens
        assertThat(actions.observe().first().map { it.id }).containsExactly(keep)
    }

    @Test
    fun `renaming wins over generated titles, blank names are ignored`() = runTest {
        val (coordinator, actions) = setUp()
        val id = coordinator.startConversation("Hi")
        actions.rename(id, "  My   run\n")
        advanceUntilIdle() // the title job runs now
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("My run")
        assertThat(conversations.getConversation(id)!!.titleSource).isEqualTo(TitleSource.USER)
        actions.rename(id, " ")
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("My run")
    }

    @Test
    fun `persona, model and effort change in one write, and nothing else does`() = runTest {
        val (_, actions) = setUp()
        val thread =
            testConversation("c1", 0).copy(
                personaId = "old",
                effortOverride = ReasoningEffort.LOW,
                incognito = true,
                toolsEnabled = true,
                toolGrants = listOf("run_shell")
            )
        conversations.saveConversation(thread)
        val seen = mutableListOf<Conversation?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            conversations.observeConversation("c1").collect { seen += it }
        }
        actions.setTarget("c1", "coach", "m1", effort = null)
        val changed = thread.copy(personaId = "coach", modelOverrideRef = "m1", effortOverride = null)
        assertThat(seen).containsExactly(thread, changed).inOrder()
    }

    @Test
    fun `an archived thread returns when it is used again`() = runTest {
        val (coordinator, actions) = setUp()
        val id = coordinator.startConversation("Hi")
        advanceUntilIdle()
        actions.setArchived(id, true)
        assertThat(actions.observe().first()).isEmpty()
        assertThat(actions.observe(archived = true).first().map { it.id }).containsExactly(id)
        coordinator.send(id, "Still there?")
        advanceUntilIdle()
        assertThat(actions.observe().first().map { it.id }).containsExactly(id)
    }

    @Test
    fun `export contains the visible branch`() = runTest {
        val (coordinator, actions) = setUp()
        val id = coordinator.startConversation("First try", listOf(Attachment("a.jpg", "image/jpeg", 1, 1)))
        advanceUntilIdle()
        coordinator.edit(id, conversations.messagesOf(id).first().id, "Second try")
        advanceUntilIdle()
        val text = actions.exportMarkdown(id, ZoneOffset.UTC)!!
        assertThat(
            text
        ).startsWith("# A short title\n\n## You · 1970-01-01 00:00\n\n_[image]_\nSecond try\n\n## claude-")
        assertThat(text).contains("Hello there.")
        assertThat(text).doesNotContain("First try")
        assertThat(actions.exportMarkdown("nope")).isNull()
    }

    @Test
    fun `what was said in incognito is never learned, even after turning it off`() = runTest {
        val (coordinator, actions) = setUp()
        val id = coordinator.startConversation("My secret is safe", incognito = true)
        advanceUntilIdle()
        assertThat(world.scheduler.scheduled).isEmpty()
        coordinator.send(id, "And another secret")
        advanceTimeBy(1) // the reply has not finished
        actions.setIncognito(id, false)
        advanceUntilIdle()
        assertThat(world.extractor.run(id)).isEqualTo(MemoryExtractor.Outcome.SKIPPED)
        coordinator.send(id, "I run on Sundays")
        advanceUntilIdle()
        world.extractor.run(id)
        val sent = (world.gateway.completed.last().second.messages.single().parts.single() as LlmPart.Text).text
        assertThat(sent).contains("I run on Sundays")
        assertThat(sent).doesNotContain("secret")
    }
}
