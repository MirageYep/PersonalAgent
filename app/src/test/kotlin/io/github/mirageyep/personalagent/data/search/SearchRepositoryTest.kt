package io.github.mirageyep.personalagent.data.search

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.repository.ConversationRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.TaskRepositoryImpl
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SearchRepositoryTest {
    private val db =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
    private val chats = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
    private val search = SearchRepositoryImpl(db.searchDao(), Dispatchers.Unconfined)
    private var seq = 0

    @After
    fun tearDown() = db.close()

    private suspend fun say(id: String, vararg parts: Any, chat: String = "c1", task: String? = null) =
        chats.saveMessage(
            Message(
                id = id,
                conversationId = chat,
                parentId = null,
                seq = seq,
                role = MessageRole.USER,
                status = MessageStatus.COMPLETE,
                createdAt = 10L + seq++,
                taskId = task,
                parts =
                    parts.mapIndexed { i, p ->
                        if (p is MessagePart) {
                            p.copy(id = "$id-$i", messageId = id, idx = i)
                        } else {
                            MessagePart("$id-$i", id, i, PartType.TEXT, text = p as String)
                        }
                    }
            )
        )

    private suspend fun found(typed: String, limit: Int = 100) =
        search.messages(SearchQuery.of(typed)!!, limit).map { it.messageId }

    @Test
    fun `messages need every word and come newest first`() = runTest {
        chats.saveConversation(testConversation("c1", 5))
        chats.saveConversation(testConversation("c2", 4).copy(archived = true))
        say("a", "A trip at the **weekend**")
        say("b", "Weekend plans, no journey")
        say("c", "The weekend\ntrip again", chat = "c2")
        assertThat(found("weekend trip")).containsExactly("c", "a").inOrder()
        assertThat(found("weekend", limit = 1)).containsExactly("c")
        assertThat(found("\"weekend trip\"")).containsExactly("c")
        val hit = search.messages(SearchQuery.of("again")!!, 1).single()
        assertThat(hit.run { listOf(conversationId, archived, at, text) })
            .containsExactly("c2", true, 12L, "The weekend\ntrip again").inOrder()
    }

    @Test
    fun `the middle of a word counts only when nothing begins like that`() = runTest {
        chats.saveConversation(testConversation("c1", 5))
        say("a", "nice weather")
        say("b", "a notebook")
        assertThat(found("ather")).containsExactly("a")
        assertThat(found("book")).containsExactly("b")
        say("c", "a book")
        assertThat(found("book")).containsExactly("c")
    }

    @Test
    fun `signs are compared as they are`() = runTest {
        chats.saveConversation(testConversation("c1", 5))
        say("a", "save 50% each month in C++")
        say("b", "save 50 dollars, C:\\temp")
        assertThat(found("50%")).containsExactly("a")
        assertThat(found("50_")).isEmpty()
        assertThat(found("C++")).containsExactly("a")
        assertThat(found("\\temp")).containsExactly("b")
    }

    @Test
    fun `one message is one hit, joined over citations, without thoughts, files and prompts of tasks`() = runTest {
        chats.saveConversation(testConversation("c1", 5))
        TaskRepositoryImpl(db.taskDao()).saveTask(testTask())
        val cited = MessagePart("", "", 0, PartType.TEXT, text = "in the snow")
        say("a", "The long run ", cited, " was long")
        say("b", MessagePart("", "", 0, PartType.THINKING, text = "long thoughts"), "ok")
        say("c", MessagePart("", "", 0, PartType.FILE, text = "long file", fileName = "a.txt"))
        say("d", "a long prompt", task = testTask().id)
        assertThat(found("long")).containsExactly("a")
        assertThat(found("\"run in the snow was\"")).containsExactly("a")
    }

    @Test
    fun `more candidates than one batch`() = runTest {
        chats.saveConversation(testConversation("c1", 5))
        // The word that decides is not the one that LIKE is asked for.
        repeat(250) { say("m$it", if (it % 100 == 0) "candidates xy" else "candidates") }
        assertThat(found("candidates xy")).containsExactly("m200", "m100", "m0").inOrder()
        assertThat(found("candidates", limit = 101)).hasSize(101)
    }

    @Test
    fun `titles are found by any part of a word, the last used first`() = runTest {
        chats.saveConversation(testConversation("c1", 5).copy(title = "Café in the snow"))
        chats.saveConversation(testConversation("c2", 9).copy(title = "Snowboard cafe"))
        chats.saveConversation(testConversation("c3", 7).copy(title = null))
        suspend fun titles(typed: String) = search.chats(SearchQuery.of(typed)!!).map { it.id }
        assertThat(titles("cafe snow")).containsExactly("c2", "c1").inOrder()
        assertThat(titles("board")).containsExactly("c2")
        assertThat(titles("nothing")).isEmpty()
    }
}
