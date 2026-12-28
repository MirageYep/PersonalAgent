package io.github.mirageyep.personalagent.domain.journal

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.testing.ChatWorld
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
class JournalTest {
    private lateinit var w: ChatWorld

    private fun journalTest(
        settings: AppSettings = AppSettings(activeModelRef = "m1"),
        block: suspend TestScope.() -> Unit
    ) = runTest {
        w = ChatWorld(this, settings) { currentTime }
        block()
    }

    private suspend fun chats() = w.conversations.conversations.value.keys

    private suspend fun shown() = w.journal.state.first()

    private suspend fun open() = checkNotNull(w.journal.open("Journal"))

    private suspend fun TestScope.write(id: String) {
        assertThat(w.coordinator.send(id, "A good day")).isTrue()
        advanceUntilIdle()
    }

    @Test
    fun `off by default, and turning it on makes one chat`() = journalTest {
        assertThat(shown()).isEqualTo(JournalState())
        assertThat(w.journal.open("Journal")).isNull()
        assertThat(chats()).isEmpty()

        w.journal.setOn(true, "Journal")
        w.journal.setOn(true, "Journal")
        val chat = checkNotNull(shown().chat)
        assertThat(chats()).containsExactly(chat.id)
        assertThat(chat.title).isEqualTo("Journal")
        assertThat(chat.titleSource).isEqualTo(TitleSource.USER)
        assertThat(chat.personaId).isEqualTo(BuiltinPersonas.JOURNAL_ID)
        assertThat(chat.toolsEnabled).isFalse()
        assertThat(chat.incognito).isFalse()
        assertThat(open()).isEqualTo(chat.id)

        write(chat.id)
        assertThat(w.gateway.completed).isEmpty() // it has a name already
        assertThat(w.conversations.messagesOf(chat.id)).hasSize(2)
    }

    @Test
    fun `a new one is incognito when chats are`() = journalTest(AppSettings(incognitoDefault = true)) {
        w.journal.setOn(true, "Journal")
        assertThat(shown().chat?.incognito).isTrue()
    }

    @Test
    fun `deleted, the next opening makes a new one, and undo brings back the old`() = journalTest {
        w.journal.setOn(true, "Journal")
        val old = open()
        write(old)
        w.threads.delete(old)
        runCurrent()
        assertThat(shown()).isEqualTo(JournalState(on = true, chat = null))
        w.threads.undoDelete(old)
        assertThat(shown().chat?.id).isEqualTo(old)

        w.threads.delete(old)
        runCurrent()
        val new = open()
        assertThat(new).isNotEqualTo(old)
        w.threads.undoDelete(old)
        advanceTimeBy(60_000)
        assertThat(shown().chat?.id).isEqualTo(new)
        assertThat(chats()).containsExactly(old, new)
        assertThat(w.settings.settings.first().isJournal(old)).isFalse()
    }

    @Test
    fun `turned off it is an ordinary chat, and on again the same one`() = journalTest {
        w.journal.setOn(true, "Journal")
        val id = open()
        write(id)
        w.journal.setOn(false, "Journal")
        assertThat(shown()).isEqualTo(JournalState())
        assertThat(chats()).containsExactly(id)
        assertThat(w.settings.settings.first().isJournal(id)).isFalse()
        w.journal.setOn(true, "Journal")
        assertThat(shown().chat?.id).isEqualTo(id)
    }

    @Test
    fun `turned off while empty it goes`() = journalTest {
        w.journal.setOn(true, "Journal")
        w.journal.setOn(false, "Journal")
        assertThat(chats()).isEmpty()
        assertThat(w.settings.settings.first().journalId).isNull()
    }

    @Test
    fun `a message brings it back from the archive`() = journalTest {
        w.journal.setOn(true, "Journal")
        val id = open()
        w.threads.setArchived(id, true)
        assertThat(shown().chat?.id).isEqualTo(id)
        write(id)
        assertThat(shown().chat?.archived).isFalse()
    }
}
