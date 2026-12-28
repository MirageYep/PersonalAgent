package io.github.mirageyep.personalagent.feature.tasks

import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** A reminder while it is written or changed by hand, in the user's time zone. */
data class ReminderDraft(
    val text: String,
    val date: LocalDate,
    val time: LocalTime,
    /** Null: once. */
    val repeat: Repeat?
) {
    constructor(text: String, first: LocalDateTime, repeat: Repeat?) :
        this(text, first.toLocalDate(), first.toLocalTime().truncatedTo(ChronoUnit.MINUTES), repeat)

    /** What is stored: the text on one line. */
    val cleanText: String get() = text.replace(Regex("\\s+"), " ").trim()

    val ready: Boolean get() = cleanText.isNotEmpty() && cleanText.length <= Reminder.MAX_TEXT_CHARS

    /**
     * How it comes back, when it [was] a repeating one before. Its days stay as long as nobody changes them, because
     * its next date may stand in for another: the 28th of February for the 31st.
     */
    fun recurrence(was: ReminderDraft?, before: Recurrence?): Recurrence? = when {
        repeat == null -> null
        before != null && was?.date == date && was.repeat == repeat -> before.at(time)
        else -> repeat.from(date.atTime(time))
    }

    /** The first time from the chosen one on. Null when a single one has passed. */
    fun first(recurrence: Recurrence?, now: Instant, zone: ZoneId): Instant? {
        val chosen = ZonedDateTime.ofLocal(date.atTime(time), zone, null).toInstant()
        return if (recurrence == null) {
            chosen.takeIf { it > now }
        } else {
            recurrence.next(maxOf(chosen.minusMillis(1), now), zone)
        }
    }

    companion object {
        /** A new one, at the next full hour. */
        fun new(now: Instant, zone: ZoneId) =
            ReminderDraft("", now.atZone(zone).toLocalDateTime().plusHours(1).truncatedTo(ChronoUnit.HOURS), null)

        /** One that is there already. After a missed time it proposes the same time of day, today or tomorrow. */
        fun of(reminder: ReminderRowUi, now: Instant, zone: ZoneId): ReminderDraft {
            val due = Instant.ofEpochMilli(reminder.dueAt).atZone(zone).toLocalDateTime()
            val here = now.atZone(zone).toLocalDateTime()
            val today = here.toLocalDate().atTime(due.toLocalTime())
            val first =
                when {
                    due > here -> due
                    today > here -> today
                    else -> today.plusDays(1)
                }
            // Days of the week that this sheet cannot offer count as "every week" and stay unless they are changed.
            return ReminderDraft(reminder.text, first, reminder.repeat?.let { Repeat.of(it) ?: Repeat.WEEKLY })
        }
    }
}
