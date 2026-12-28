package io.github.mirageyep.personalagent.domain.today

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import javax.inject.Inject

/** What the user wrote on this date some time ago, either in a chat or as a note. */
data class Moment(
    val day: LocalDate,
    /** One of the two is 0. */
    val years: Int,
    val months: Int,
    val text: String,
    val chatId: String? = null,
    val messageId: String? = null,
    val noteId: String? = null
)

/** "On this day" (PLAN §9.5.3): found on the phone, one entry for each of at most three dates. */
class Moments
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val notes: NoteRepository
) {
    suspend fun of(today: LocalDate, zone: ZoneId, hidden: Set<LocalDate>, journalId: String?): List<Moment> {
        val oldest = conversations.oldestMessageAt()?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val found = ArrayList<Moment>()
        for (date in dates(today, oldest ?: today)) {
            if (found.size == MAX) break
            if (date.days.any { it in hidden }) continue
            entry(date, zone, journalId)?.let { found += it }
        }
        return found
    }

    /** The longest entry of the journal, else of a note, else of another chat. */
    private suspend fun entry(date: PastDate, zone: ZoneId, journalId: String?): Moment? {
        val from = date.days.first().atStartOfDay(zone).toInstant().toEpochMilli()
        val until = date.days.last().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        fun moment(at: Long, text: String) =
            Moment(Instant.ofEpochMilli(at).atZone(zone).toLocalDate(), date.years, date.months, text)
        val written =
            conversations.writtenBetween(from, until).map {
                it to withoutQuestion(it.text)
            }.filter { isWorth(it.second) }
        val (own, others) = written.partition { it.first.conversationId == journalId }

        fun longest(list: List<Pair<MessageHit, String>>) = list.maxByOrNull { it.second.length }?.let { (hit, text) ->
            moment(hit.at, text).copy(chatId = hit.conversationId, messageId = hit.messageId)
        }
        longest(own)?.let { return it }
        return notes.createdBetween(from, until)
            .map { it to listOf(it.title, it.body).filter { t -> t.isNotBlank() }.joinToString("\n") }
            .filter { isWorth(it.second) }
            .maxByOrNull { it.second.length }
            ?.let { (note, text) -> moment(note.createdAt, text).copy(noteId = note.id) }
            ?: longest(others)
    }

    /** One date of the past. Two days only for 28 February, which stands for the 29th too. */
    internal data class PastDate(val days: List<LocalDate>, val years: Int = 0, val months: Int = 0)

    companion object {
        const val MAX = 3
        private const val MAX_YEARS = 10
        private const val MIN_TOKENS = 12
        private val LEAP_DAY = MonthDay.of(2, 29)

        /** In the order in which they are shown: a year ago, older years, then 6, 3 and 1 months ago. */
        internal fun dates(today: LocalDate, oldest: LocalDate): List<PastDate> {
            val day = MonthDay.from(today)
            val years =
                (1..MAX_YEARS).map { it to today.year - it }
                    .filter { (_, year) -> day.isValidYear(year) }
                    .map { (ago, year) ->
                        val leapDay = LEAP_DAY.takeIf { day == MonthDay.of(2, 28) && it.isValidYear(year) }
                        // In a leap year the 29th has a day of its own.
                        val both = leapDay.takeUnless { today.isLeapYear }
                        PastDate(listOfNotNull(day.atYear(year), both?.atYear(year)), years = ago)
                    }
            val months =
                listOf(6L, 3L, 1L).map { it to today.minusMonths(it) }
                    .filter { (_, date) -> date.dayOfMonth == today.dayOfMonth }
                    .map { (ago, date) -> PastDate(listOf(date), months = ago.toInt()) }
            return (years + months).filter { it.days.last() >= oldest }
        }

        /** Without the question of a check-in, which stands above its answer as a quote. */
        internal fun withoutQuestion(text: String): String =
            text.trim().lines().dropWhile { it.startsWith("> ") || it.isBlank() }.joinToString("\n").trim()

        private fun isWorth(text: String) =
            ContextWindowPlanner.estimateText(text) >= MIN_TOKENS && !SensitiveContentFilter.isSensitive(text)
    }
}
