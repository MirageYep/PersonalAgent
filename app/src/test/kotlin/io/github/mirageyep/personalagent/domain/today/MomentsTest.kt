package io.github.mirageyep.personalagent.domain.today

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemNotes
import io.github.mirageyep.personalagent.testing.testConversation
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** "On this day" (PLAN §9.5.3). */
class MomentsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 28)
    private val conversations = MemConversations()
    private val notes = MemNotes()
    private val moments = Moments(conversations, notes)
    private val long = "We walked along the river until the lights came on, and talked about "

    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()

    private suspend fun write(chat: String, time: String, text: String) {
        val id = "$chat-$time"
        conversations.saveConversation(testConversation(chat, 1).copy(activeLeafId = id))
        val part = MessagePart("$id-p", id, 0, PartType.TEXT, text)
        conversations.saveMessage(
            Message(
                id,
                chat,
                null,
                0,
                MessageRole.USER,
                MessageStatus.COMPLETE,
                createdAt = at(time),
                parts = listOf(part)
            )
        )
    }

    private suspend fun found(hidden: Set<LocalDate> = emptySet()) = moments.of(today, zone, hidden, "journal")

    private fun dates(today: String, oldest: String = "2000-01-01") =
        Moments.dates(LocalDate.parse(today), LocalDate.parse(oldest))
            .map { d -> d.days.joinToString("+") }

    @Test
    fun `a year ago comes first, then older years, then months, back to the oldest message`() {
        assertThat(dates("2026-12-28", oldest = "2023-12-28"))
            .containsExactly("2025-12-28", "2024-12-28", "2023-12-28", "2026-06-28", "2026-09-28", "2026-11-28")
            .inOrder()
        assertThat(dates("2026-12-28")).hasSize(13)
        // A month without the day has none.
        assertThat(dates("2026-12-31", oldest = "2026-01-01")).isEmpty()
        assertThat(dates("2026-05-31", oldest = "2026-01-01")).isEmpty()
        assertThat(dates("2026-08-31", oldest = "2026-01-01")).containsExactly("2026-05-31", "2026-07-31").inOrder()
    }

    @Test
    fun `the 29th of February shows on the 28th in a year without one`() {
        assertThat(dates("2026-02-28", oldest = "2023-06-01"))
            .containsExactly("2025-02-28", "2024-02-28+2024-02-29", "2025-08-28", "2025-11-28", "2026-01-28").inOrder()
        assertThat(dates("2028-02-28", oldest = "2024-01-01")).contains("2024-02-28")
        assertThat(
            dates("2028-02-29", oldest = "2020-01-01").take(2)
        ).containsExactly("2024-02-29", "2020-02-29").inOrder()
    }

    @Test
    fun `each date has one entry - the journal's, else a note's, else another chat's - and there are three at most`() =
        runTest {
            write("journal", "2025-12-28T09:00", long + "Mia.")
            write("other", "2025-12-28T10:00", long + "everything else that came to our minds.")
            write("chat", "2024-12-28T23:59", long + "work.")
            notes.save(Note("n", "Sea", long + "the sea.", createdAt = at("2026-06-28T00:00"), updatedAt = 0))
            write("chat2", "2026-06-28T12:00", long + "nothing at all, for hours and hours and hours.")
            write("chat3", "2026-09-28T12:00", long + "autumn.")
            val list = found()
            assertThat(list.map { it.chatId ?: it.noteId }).containsExactly("journal", "chat", "n").inOrder()
            assertThat(list.map { it.years to it.months }).containsExactly(1 to 0, 2 to 0, 0 to 6).inOrder()
            assertThat(list[0].messageId).isEqualTo("journal-2025-12-28T09:00")
            assertThat(list[2].text).startsWith("Sea\nWe walked")
            // A hidden day makes room.
            assertThat(found(setOf(LocalDate.of(2025, 12, 28))).map { it.chatId ?: it.noteId })
                .containsExactly("chat", "n", "chat3").inOrder()
        }

    @Test
    fun `short texts, secrets and the question of a check-in do not show`() = runTest {
        write("a", "2025-12-28T09:00", "Good night!")
        write("b", "2024-12-28T09:00", long + "it. My password is hunter2")
        write("c", "2023-12-28T09:00", "> What was good today, and what would you like to remember of it?\n\nCake.")
        write("d", "2022-12-28T09:00", "> How was your day?\n\n" + long + "cake.")
        assertThat(found().single().text).isEqualTo(long + "cake.")
    }

    @Test
    fun `without anything old there is nothing`() = runTest {
        assertThat(found()).isEmpty()
        write("a", "2026-12-28T09:00", long + "today.")
        assertThat(found()).isEmpty()
    }
}
