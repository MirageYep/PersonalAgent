package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.cutText
import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * The user's last seven days as a text file that goes along with a scheduled task (PLAN §9.5.2). It leaves out what
 * [ConversationRepository.writtenSince] does, every reply and sensitive memories, and removes secrets.
 */
class WeekDigest
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val memories: MemoryRepository,
    private val reminders: ReminderRepository,
    private val notes: NoteRepository,
    private val profile: ProfileRepository,
    private val clock: Clock
) {
    /** All of it is from the last seven days, except the goals. */
    data class Week(
        /** Oldest first. */
        val written: List<MessageHit>,
        val goals: List<Memory> = emptyList(),
        val memories: List<Memory> = emptyList(),
        /** Those that came. */
        val reminders: List<Reminder> = emptyList(),
        /** Those that were made or changed. */
        val notes: List<Note> = emptyList()
    )

    /** Null when the user wrote nothing in a chat that counts. */
    suspend fun file(): TextFile? {
        val now = Instant.ofEpochMilli(clock.now()).atZone(PromptBuilder.zone(profile.profile.first()))
        val since = now.minusDays(DAYS).toInstant().toEpochMilli()
        val written = conversations.writtenSince(since).filter { it.text.isNotBlank() }
        if (written.isEmpty()) return null
        val known = memories.observeMemories().first().filter { !it.sensitive }.sortedByDescending { it.importance }
        val (goals, others) = known.partition { it.type == MemoryType.GOAL }
        val came = reminders.withStatus(ReminderStatus.FIRED) + reminders.withStatus(ReminderStatus.PENDING)
        val week =
            Week(
                written = written,
                goals = goals,
                memories = others.filter { it.createdAt >= since },
                reminders = came.filter { (it.firedAt ?: 0) >= since }.sortedBy { it.firedAt },
                notes = notes.newest(MAX_NOTES).filter { it.updatedAt >= since }
            )
        return TextFile(FILE_NAME, "text/markdown", text(week, now))
    }

    private class Line(val chat: String, val title: String?, val at: ZonedDateTime, val text: String) {
        val size = tokens(toString())

        override fun toString() = "- ${dayTime.format(at)}: $text"
    }

    companion object {
        const val FILE_NAME = "week.md"

        /** By [ContextWindowPlanner.estimateText]: about 21,000 characters of English, or 6,000 of Chinese. */
        const val MAX_TOKENS = 6_000

        /** For each list besides the messages, which so get more than half of the file. */
        private const val LIST_TOKENS = 600

        /** Of one chat on one day. */
        const val MAX_MESSAGES = 10
        const val MAX_MESSAGE_CHARS = 300
        private const val MAX_NOTES = 50
        private const val DAYS = 7L

        // The words are for the model, like those of the system prompt.
        private val day = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
        private val dayTime = DateTimeFormatter.ofPattern("EEE, d MMM HH:mm", Locale.ENGLISH)

        fun text(week: Week, now: ZonedDateTime): String {
            val head =
                "# The user's last 7 days\n\n${day.format(now.minusDays(DAYS))} to ${day.format(now)}, collected by " +
                    "the Cupcake app. The messages are what the user wrote; the replies are not here. … marks a cut."
            val goals = list("Goals", week.goals.map { it.content })
            val rest =
                listOfNotNull(
                    list("New memories", week.memories.map { it.content }),
                    list(
                        "Reminders that came",
                        week.reminders.map {
                            val at = Instant.ofEpochMilli(it.firedAt ?: it.dueAt).atZone(now.zone)
                            "${dayTime.format(at)}: ${it.text}"
                        }
                    ),
                    list("Notes made or changed", week.notes.map { it.title })
                )
            val room = MAX_TOKENS - (listOfNotNull(head, goals) + rest).sumOf { tokens(it) + 1 }
            val messages = messages(week.written.map { it.line(now) }.filter { it.text.isNotEmpty() }, room)
            return (listOfNotNull(head, goals, messages) + rest).joinToString("\n\n", postfix = "\n")
        }

        private fun MessageHit.line(now: ZonedDateTime) = Line(
            chat = conversationId,
            title = conversationTitle?.let(::clean)?.ifEmpty { null },
            at = Instant.ofEpochMilli(at).atZone(now.zone),
            text = clean(text)
        )

        private fun list(title: String, lines: List<String>): String? {
            var left = LIST_TOKENS
            return lines.map { "- " + clean(it) }.distinct()
                .takeWhile { line ->
                    left -= tokens(line)
                    left >= 0
                }
                .ifEmpty { null }
                ?.joinToString("\n", prefix = "## $title\n\n")
        }

        /**
         * By chat. When there is not [room] for all, every chat keeps its longest message of each day before any gets
         * a second one: the long ones say the most, and no day is lost.
         */
        private fun messages(lines: List<Line>, room: Int): String {
            var left = room - lines.distinctBy { it.chat }.sumOf { tokens(heading(it)) }
            val kept =
                lines.groupBy { it.chat to it.at.toLocalDate() }.values
                    .flatMap { day -> day.sortedByDescending { it.text.length }.take(MAX_MESSAGES).withIndex() }
                    .sortedBy { it.index }
                    .map { it.value }
                    .filter { line -> (line.size <= left).also { if (it) left -= line.size } }
            return kept.sortedBy { it.at }.groupBy { it.chat }.values
                .joinToString("\n\n", prefix = "## Messages by chat\n\n") { chat ->
                    chat.joinToString("\n", prefix = heading(chat.first()))
                }
        }

        private fun heading(line: Line) = "### ${line.title ?: "Without a title"}\n\n"

        /** One line without secrets. They are removed before the text is cut, because half a secret is not recognized. */
        private fun clean(text: String): String {
            val line = SensitiveContentFilter.redact(text).replace(Regex("\\s+"), " ").trim()
            return if (line.length <= MAX_MESSAGE_CHARS) line else cutText(line, MAX_MESSAGE_CHARS).trimEnd() + "…"
        }

        private fun tokens(text: String) = ContextWindowPlanner.estimateText(text)
    }
}
