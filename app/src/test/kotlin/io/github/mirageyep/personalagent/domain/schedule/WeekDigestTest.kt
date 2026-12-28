package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The file that "Add my week" sends (PLAN §9.5.2). What the database leaves out is tested in `DatabaseTest`. */
class WeekDigestTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = LocalDateTime.parse("2026-12-27T18:00").atZone(zone)

    private fun at(local: String) = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun said(text: String, at: String, chat: String = "c1", title: String? = "Training") =
        MessageHit(chat, "$chat $at", title, archived = false, text, at(at))

    private fun reminder(text: String, firedAt: String?, status: ReminderStatus = ReminderStatus.FIRED) = Reminder(
        text,
        text,
        at("2026-12-30T18:00"),
        zone.id,
        status,
        createdAt = 0,
        updatedAt = 0,
        firedAt = firedAt?.let(::at)
    )

    private fun note(title: String, changed: String) =
        Note(title, title, "The text stays here.", createdAt = 0, updatedAt = at(changed))

    @Test
    fun `the file has the goals, the messages by chat and what else happened`() {
        val week =
            WeekDigest.Week(
                written =
                    listOf(
                        said("I ran 5 km\nand my knee hurts.", "2026-12-21T08:12"),
                        said("What can I cook with leeks?", "2026-12-22T12:00", "c2", null),
                        said("10 km today!", "2026-12-23T19:40")
                    ),
                goals = listOf(testMemory("g", "Wants to run a half marathon in May.", MemoryType.GOAL)),
                memories = listOf(testMemory("m", "Likes leeks.")),
                reminders = listOf(reminder("Call Mom", "2026-12-22T18:00")),
                notes = listOf(note("Packing list", "2026-12-24T09:00"))
            )
        assertThat(WeekDigest.text(week, now)).isEqualTo(
            """
            # The user's last 7 days

            Sun, 20 Dec 2026 to Sun, 27 Dec 2026, collected by the Cupcake app. The messages are what the user wrote; the replies are not here. … marks a cut.

            ## Goals

            - Wants to run a half marathon in May.

            ## Messages by chat

            ### Training

            - Mon, 21 Dec 08:12: I ran 5 km and my knee hurts.
            - Wed, 23 Dec 19:40: 10 km today!

            ### Without a title

            - Tue, 22 Dec 12:00: What can I cook with leeks?

            ## New memories

            - Likes leeks.

            ## Reminders that came

            - Tue, 22 Dec 18:00: Call Mom

            ## Notes made or changed

            - Packing list

            """.trimIndent()
        )
    }

    @Test
    fun `secrets are removed, also one that the cut would have left half of`() {
        val key = "sk-test-abcdefghijklmnopqrstuvwxyz"
        val week =
            WeekDigest.Week(
                written =
                    listOf(
                        said("My password is hunter2", "2026-12-21T08:12", title = "Key $key"),
                        said("a".repeat(289) + " " + key, "2026-12-22T08:12")
                    ),
                goals = listOf(testMemory("g", "Pays with 4111 1111 1111 1111.", MemoryType.GOAL)),
                notes = listOf(note(key, "2026-12-24T09:00"))
            )
        val text = WeekDigest.text(week, now)
        for (secret in listOf("sk-test", "hunter2", "4111")) assertThat(text).doesNotContain(secret)
        assertThat(text).contains("### Key [removed]")
    }

    private fun full(chats: Int, perDay: Int, text: (Int) -> String) = WeekDigest.Week(
        (0..6).flatMap { day ->
            (0 until chats).flatMap { chat ->
                (0 until perDay).map { i ->
                    val time = LocalDate.of(2026, 12, 21).plusDays(day.toLong()).atTime(8 + i / 60, i % 60)
                    said("$i " + text(i), time.toString(), "c$chat", "Chat $chat")
                }
            }
        }
    )

    private fun lines(text: String) = text.lines().filter { it.startsWith("- ") }

    @Test
    fun `a chat shows its ten longest messages of a day, in their order`() {
        val lines = lines(WeekDigest.text(full(chats = 1, perDay = 30) { i -> "x".repeat(i % 15) }, now))
        assertThat(lines).hasSize(70)
        val monday = lines.take(10).map { it.substringAfter("08:").substringBefore(":").toInt() }
        assertThat(monday).containsExactly(10, 11, 12, 13, 14, 25, 26, 27, 28, 29).inOrder()
    }

    @Test
    fun `a full week stays small, and no day of a chat is lost`() {
        for (long in listOf("word ".repeat(100), "长".repeat(280))) {
            val week =
                full(chats = 2, perDay = 40) { long }.copy(
                    goals = List(100) { testMemory("g$it", "$it $long".take(200), MemoryType.GOAL) },
                    notes = List(50) { note("$it $long".take(100), "2026-12-24T09:00") }
                )
            val text = WeekDigest.text(week, now)
            assertThat(ContextWindowPlanner.estimateText(text)).isAtMost(WeekDigest.MAX_TOKENS)
            val chats = text.substringAfter("## Messages by chat").substringBefore("## Notes").split("### ").drop(1)
            assertThat(chats.map { it.lines().first() }).containsExactly("Chat 0", "Chat 1").inOrder()
            for (chat in chats) assertThat(lines(chat).map { it.substringBefore(" Dec") }.toSet()).hasSize(7)
        }
    }

    @Test
    fun `it takes what belongs to the last seven days, and every goal`() = runTest {
        val w = world()
        w.memories.saveMemory(testMemory("g", "Wants to learn Dutch.", MemoryType.GOAL, at = 1))
        w.memories.saveMemory(testMemory("new", "Has a cat.", at = at("2026-12-22T10:00")))
        w.memories.saveMemory(testMemory("old", "Has a dog.", at = at("2026-12-19T10:00")))
        w.memories.saveMemory(testMemory("s", "Is ill.", at = at("2026-12-22T10:00")).copy(sensitive = true))
        w.notes.save(note("New note", "2026-12-26T10:00"))
        w.notes.save(note("Old note", "2026-12-20T17:59"))
        w.reminderRows.save(reminder("Came", "2026-12-21T10:00"))
        w.reminderRows.save(reminder("Comes back", "2026-12-23T10:00", ReminderStatus.PENDING))
        w.reminderRows.save(reminder("Came long ago", "2026-12-01T10:00"))
        w.reminderRows.save(reminder("Not yet", null, ReminderStatus.PENDING))
        assertThat(w.week.file()).isNull()

        val chat = w.coordinator.startConversation("Hello Cupcake!")
        w.coordinator.awaitReply(chat)
        val file = w.week.file()!!
        assertThat(file.name).isEqualTo("week.md")
        assertThat(lines(file.text)).containsExactly(
            "- Wants to learn Dutch.",
            "- Sun, 27 Dec 18:00: Hello Cupcake!",
            "- Has a cat.",
            "- Mon, 21 Dec 10:00: Came",
            "- Wed, 23 Dec 10:00: Comes back",
            "- New note"
        ).inOrder()
    }

    @Test
    fun `incognito chats and the prompts of tasks are not the user's week`() = runTest {
        val w = world()
        w.coordinator.awaitReply(w.coordinator.startConversation("A secret", incognito = true))
        val task = w.coordinator.startConversation("Find good news.", taskId = "t")
        w.coordinator.awaitReply(task)
        assertThat(w.week.file()).isNull()
        w.coordinator.send(task, "Tell me more about the first one.")
        w.coordinator.awaitReply(task)
        assertThat(
            lines(w.week.file()!!.text)
        ).containsExactly("- Sun, 27 Dec 18:00: Tell me more about the first one.")
    }

    private fun TestScope.world() = ChatWorld(this) { now.toInstant().toEpochMilli() }
        .also { w -> w.profile.profile.value = UserProfile(timeZoneId = zone.id) }
}
