package io.github.mirageyep.personalagent.data.search

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.search.SearchText
import io.github.mirageyep.personalagent.testing.testConversation
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MessageIndexTest {
    private fun world(file: Boolean = false, test: suspend SearchWorld.() -> Unit) = runBlocking {
        SearchWorld(file).run {
            chats.saveConversation(testConversation("c1", 5))
            test()
            close()
        }
    }

    /** Only the index knows accents, so a hit shows who answered. */
    private suspend fun SearchWorld.indexAnswers() = found("cafe").isNotEmpty()

    @Test
    fun `it fills itself, and until then the chats answer`() = world {
        repeat(120) { say("m$it", "Café number $it") }
        assertThat(index.missing).isNull()
        assertThat(found("Café", limit = 200)).hasSize(120)
        assertThat(indexAnswers()).isFalse()
        watch()
        settle()
        assertThat(indexed()).hasSize(120)
        assertThat(found("cafe number", limit = 200)).isEqualTo(List(120) { "m${119 - it}" })
        assertThat(count("SELECT COUNT(*) FROM message_search")).isEqualTo(120)
    }

    @Test
    fun `a reply is found while it is written, after it, and when it goes on`() = world {
        watch()
        settle()
        say("r", "The first café", status = MessageStatus.STREAMING, at = 1)
        assertThat(found("first")).containsExactly("r")
        say("r", "The first café opens", status = MessageStatus.STREAMING, at = 1)
        assertThat(found("opens")).containsExactly("r")
        assertThat(index.missing).containsExactly("r")
        say("r", "The first café opens", status = MessageStatus.CANCELLED, at = 1)
        assertThat(found("opens")).containsExactly("r")
        settle()
        assertThat(found("cafe")).containsExactly("r")
        // Continue writes under the same id.
        say("r", "The first café opens at nine", status = MessageStatus.STREAMING, at = 1)
        assertThat(found("nine")).containsExactly("r")
        assertThat(found("first")).containsExactly("r")
        until { indexed().isEmpty() }
        say("r", "The first café opens at nine", at = 1)
        settle()
        assertThat(found("cafe nine")).containsExactly("r")
    }

    @Test
    fun `what the last process left is repaired`() = world {
        say("a", "one café")
        say("b", "two", status = MessageStatus.STREAMING)
        watch()
        until { index.missing == setOf("b") }
        stop()
        // The text of a changed, and nobody told the index.
        db.openHelper.writableDatabase.execSQL("UPDATE message_parts SET text = 'three cafés' WHERE message_id = 'a'")
        restart()
        until { index.missing?.isEmpty() == true && indexed().size == 2 }
        assertThat(found("cafes three")).containsExactly("a")
        assertThat(found("one")).isEmpty()
        assertThat(found("two")).containsExactly("b")
    }

    @Test
    fun `clearing leaves no word behind, and new messages are found`() = world {
        repeat(60) { say("m$it", "secret word$it café") }
        watch()
        settle()
        db.clearAllTables()
        index.clear()
        for (table in listOf("message_terms", "message_search_segdir", "message_search_segments")) {
            assertWithMessage(table).that(count("SELECT COUNT(*) FROM $table")).isEqualTo(0)
        }
        chats.saveConversation(testConversation("c1", 5))
        say("new", "a new café")
        settle()
        assertThat(found("cafe")).containsExactly("new")
    }

    @Test
    fun `clearing does not wait until everything is in the index`() = world {
        repeat(1_500) { say("m$it", "secret word$it café") }
        restart()
        until { indexed().size >= 50 }
        db.clearAllTables()
        index.clear()
        assertThat(count("SELECT COUNT(*) FROM message_terms")).isEqualTo(0)
        settle()
        assertThat(count("SELECT COUNT(*) FROM message_search_segdir")).isEqualTo(0)
    }

    @Test
    fun `a backup that comes in while the index fills is found at once`() = world {
        repeat(1_500) { say("m$it", "word$it café") }
        restart()
        until { indexed().size >= 50 }
        say("new", "word0 again", into = beside)
        index.restored()
        while (index.missing == null) {
            assertThat(found("word0")).containsExactly("m0", "new")
            delay(5)
        }
        assertThat(found("word0")).containsExactly("m0", "new")
    }

    @Test
    fun `an index that fails costs nothing but its speed`() = world {
        say("a", "one café")
        watch()
        settle()
        searchDb.openHelper.writableDatabase.execSQL("DROP TABLE message_search")
        assertThat(found("one")).containsExactly("a")
        assertThat(index.missing).isNull()
        say("b", "one more")
        assertThat(found("one")).containsExactly("b", "a").inOrder()
        chats.deleteMessage("a")
        assertThat(found("one")).containsExactly("b")
    }

    @Test
    fun `a big fill leaves no big log`() = world(file = true) {
        repeat(MessageIndex.MANY + 10) { say("m$it", "word$it café") }
        restart()
        settle()
        val file = ApplicationProvider.getApplicationContext<Context>().getDatabasePath(SearchDatabase.NAME)
        assertThat(File(file.path + "-wal").length()).isLessThan(file.length() / 4)
    }

    @Test
    fun `a damaged index never touches the chats`() = world(file = true) {
        repeat(200) { say("m$it", "word$it café") }
        watch()
        settle()
        stop()
        searchDb.close()
        val context = ApplicationProvider.getApplicationContext<Context>()
        SQLiteDatabase.openDatabase(
            context.getDatabasePath(SearchDatabase.NAME).path,
            null,
            SQLiteDatabase.OPEN_READWRITE
        ).use { it.execSQL("UPDATE message_search_segdir SET root = x'00ff0301020304ffffffff'") }
        reopenIndex()
        watch()
        until { index.missing?.isEmpty() == true }
        assertThat(found("word7")).contains("m7")
        assertThat(found("Café", limit = 300)).hasSize(200)
        assertThat(context.getDatabasePath("chats.db").exists()).isTrue()
        say("new", "word7 again")
        assertThat(found("again")).containsExactly("new")
    }

    @Test
    fun `the query uses the full text index`() = world {
        val plan =
            searchDb.openHelper.readableDatabase.query(
                "EXPLAIN QUERY PLAN SELECT t.message_id FROM message_search JOIN message_terms t " +
                    "ON t.id = message_search.rowid WHERE message_search MATCH '\"a*\"' ORDER BY t.at DESC"
            ).use { c -> buildList { while (c.moveToNext()) add(c.getString(3)) } }
        assertThat(plan.joinToString()).contains("VIRTUAL TABLE INDEX")
    }

    @Test
    fun `random work never hides a message`() {
        assertThat((1..5).sumOf(::randomWork)).isGreaterThan(100)
    }

    /** Returns how many searches were compared. */
    private fun randomWork(seed: Int): Int {
        var checked = 0
        world { checked = randomWork(Random(seed)) }
        return checked
    }

    private suspend fun SearchWorld.randomWork(random: Random): Int {
        val words = listOf("run", "running", "上海", "天气", "菜", "**bold**", "C++", "don’t", "a_b", "50%", "tea", "x\ny")
        fun text() = List(random.nextInt(1, 8)) {
            words.random(random)
        }.joinToString(if (random.nextBoolean()) " " else "")
        val now = HashMap<String, String>()
        watch()
        var checked = 0
        repeat(400) { step ->
            when (random.nextInt(12)) {
                in 0..5 -> {
                    val id = "m${random.nextInt(60)}"
                    // As the app does it: a reply that goes on keeps what it had.
                    now[id] = now[id]?.plus(" ").orEmpty() + text()
                    val status = listOf(
                        MessageStatus.STREAMING,
                        MessageStatus.COMPLETE,
                        MessageStatus.ERROR
                    ).random(random)
                    say(id, now.getValue(id), status = status, at = id.drop(1).toInt())
                }

                6 -> now.keys.randomOrNull(random)?.let {
                    chats.deleteMessage(it)
                    now -= it
                }

                7 -> if (random.nextInt(4) == 0) restart()

                8 -> if (index.missing != null && now.isNotEmpty() && random.nextBoolean()) index.restored()

                else -> {
                    val query = SearchQuery.of(text().take(8)) ?: return@repeat
                    val plain = now.mapValues { SearchText.plain(it.value) }
                    val expected = plain.filterValues { query.find(it, anywhere = false) != null }.keys
                    // What is being written is looked through with LIKE, which knows no Markdown.
                    val before = index.missing ?: return@repeat
                    val got = search.messages(query, 100).map { it.messageId }
                    val open = before + (index.missing ?: return@repeat)
                    if ((expected - open).isNotEmpty()) {
                        checked++
                        assertWithMessage("step $step ${query.parts}").that(expected).containsAtLeastElementsIn(got)
                        assertWithMessage(
                            "step $step ${query.parts}"
                        ).that(got).containsAtLeastElementsIn(expected - open)
                        assertThat(got).isEqualTo(got.sortedByDescending { it.drop(1).toInt() })
                    }
                }
            }
            if (step % 7 == 0) until { index.missing != null }
        }
        restart()
        settle()
        until { indexed().toSet() == now.keys }
        searchDb.openHelper.writableDatabase.execSQL(
            "INSERT INTO message_search(message_search) VALUES('integrity-check')"
        )
        return checked
    }
}
