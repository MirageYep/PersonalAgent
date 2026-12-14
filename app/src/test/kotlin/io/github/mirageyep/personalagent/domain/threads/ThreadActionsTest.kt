package io.github.mirageyep.personalagent.domain.threads

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.TitleGenerator
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.testing.FakeAttachmentStore
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadActionsTest {
    private val conversations = MemConversations()
    private val store = FakeAttachmentStore()

    private fun TestScope.setUp(): Pair<GenerationCoordinator, ThreadActions> {
        var next = 0
        val gateway = FakeLlmGateway()
        val settings = MemSettings(AppSettings(activeModelRef = "m1"))
        val providers = MemProviders(testProvider())
        val models = MemModels(testModel())
        val coordinator =
            GenerationCoordinator(
                conversations,
                settings,
                MemProfile(),
                MemUsage(),
                TargetResolver(providers, models, MemPersonas(BuiltinPersonas.all(0)), settings),
                gateway,
                TitleGenerator(gateway, conversations, providers, models, settings, MemCatalog()),
                store,
                Clock { currentTime },
                IdGenerator { "id${next++}" },
                this
            )
        return coordinator to ThreadActions(conversations, coordinator, store, this)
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
}
