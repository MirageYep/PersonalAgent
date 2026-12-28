package io.github.mirageyep.personalagent.domain.tools.everyday

import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Every text the everyday tools send back to the model (PLAN §9.3.3). Never empty; the wording never changes. */
object EverydayResults {
    // ---- search_notes ----

    const val NO_NOTES = "There are no notes yet."

    fun noMatch(query: String) = "No notes match \"$query\"."

    fun matches(query: String, count: Int) =
        if (count == 1) "1 note matches \"$query\":" else "$count notes match \"$query\":"

    fun newest(count: Int) = if (count == 1) "The newest note:" else "The $count newest notes:"

    fun listEntry(n: Int, note: Note, zone: ZoneId, excerpt: String, more: Int): String = buildString {
        append("[$n] id: ${note.id}\n")
        append("title: ${note.title}\n")
        append("updated: ${TimeText.shortDateTime(note.updatedAt, zone)}\n")
        append("text: $excerpt")
        if (more > 0) append("\n[+$more more characters; read it with note_id]")
    }

    fun fullNote(note: Note, zone: ZoneId): String =
        "id: ${note.id}\ntitle: ${note.title}\nupdated: ${TimeText.shortDateTime(note.updatedAt, zone)}\n" +
            "<note>\n${note.body.replace("</note", "‹/note")}\n</note>"

    // ---- save_note ----

    fun saved(title: String, id: String) = "Saved note \"$title\" (id: $id)."

    fun appended(title: String, id: String) = "Added to note \"$title\" (id: $id)."

    fun replaced(title: String, id: String) = "Replaced the text of note \"$title\" (id: $id)."

    // ---- remember ----

    fun remembered(content: String) = "Remembered: \"$content\". The user can see it in the chat and undo it."

    fun forReview(content: String) = "Saved for the user to review: \"$content\". It is used once they keep it."

    fun known(content: String) = "Already in memory: \"$content\"."

    const val DECLINED = "Not saved: the user discarded this before."
    const val FORGOTTEN = "Not saved: the user asked to forget this before."
    const val SENSITIVE = "Not saved: it looks like a password, key or card number, which Cupcake never stores."

    const val STOPPED = "Stopped by the user."

    // ---- create_reminder ----

    fun reminderSet(due: String, zone: String, relative: String, text: String) =
        "Reminder set for $due ($zone), $relative: \"$text\"."

    /** Appended to [reminderSet]. */
    fun reminderRepeats(repeat: Recurrence): String = when (repeat) {
        is Recurrence.Weekly ->
            when (Repeat.of(repeat)) {
                Repeat.DAILY -> " It repeats every day."
                Repeat.WEEKDAYS -> " It repeats every day from Monday to Friday."
                else -> " It repeats every ${repeat.days.first().getDisplayName(TextStyle.FULL, Locale.ENGLISH)}."
            }

        is Recurrence.Monthly ->
            " It repeats every month on day ${repeat.day}" +
                (if (repeat.day > 28) ", in shorter months on the last day." else ".")

        is Recurrence.Yearly ->
            " It repeats every year on ${repeat.date.dayOfMonth} " +
                "${repeat.date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}."
    }

    val REMINDER_REPEAT = "repeat must be one of ${Repeat.entries.joinToString { it.name.lowercase() }}."
    const val REMINDER_INEXACT = " Exact alarms are not allowed on this phone, so it may come up to an hour late."
    const val REMINDER_BLOCKED =
        " Notifications are off for Cupcake, so it will only show in the app until the user allows them."
    const val REMINDER_ONE_OF = "give exactly one of due_at or in_minutes."
    const val REMINDER_FORMAT = "due_at must look like 2026-12-24T18:00, optionally with Z or an offset such as +08:00."
    const val REMINDER_TOO_FAR = "reminders can be at most one year ahead."
    const val REMINDER_TEXT_TOO_LONG = "text is longer than 200 characters."
    const val REMINDER_MINUTES = "in_minutes must be 1 to 525600."
    const val REMINDER_FULL = "100 reminders are already set; the user has to cancel some first."

    fun reminderPassed(now: String, zone: String) =
        "that time has passed (it is now $now in $zone). Pick a later time or ask the user."

    // ---- web_fetch errors ----

    const val WEB_SCHEME = "web_fetch only opens http:// and https:// addresses."
    const val WEB_USER_INFO = "the address contains a user name or password; web_fetch does not send those."
    const val WEB_LAN_PERMISSION =
        "Android does not let Cupcake reach the local network; the user can allow it in Android's app settings."
    const val WEB_TOO_MANY_REDIRECTS = "more than 5 redirects."

    fun webLocal(url: String) =
        "$url is a local address (this phone or its network). Cupcake opens only public addresses unless the user " +
            "allows local ones in Tool settings."

    fun webInvalid(url: String) = "$url is not a valid address."

    fun webDns(host: String) = "could not find the server $host."

    fun webConnect(host: String) = "could not connect to $host."

    fun webTimeout(host: String) = "$host did not answer within 30 s."

    fun webTls(host: String) = "the secure connection to $host failed (certificate or TLS problem)."

    fun webRedirectLocal(url: String) = "a redirect led to a local address ($url), which is not allowed."

    fun webStatus(status: Int) =
        "the server answered HTTP $status" + (HTTP_REASONS[status]?.let { " ($it)" } ?: "") + "."

    fun webPdf(url: String, size: String?) =
        "$url is a PDF${size?.let { " ($it)" }.orEmpty()}; web_fetch reads web pages, text and JSON only."

    fun webBinary(url: String, type: String) = "$url is $type; web_fetch reads web pages, text and JSON only."

    fun webOffset(offset: Int, length: Int) = "offset $offset is past the end of the text ($length characters)."

    private val HTTP_REASONS =
        mapOf(
            400 to "Bad Request", 401 to "Unauthorized", 402 to "Payment Required", 403 to "Forbidden",
            404 to "Not Found", 405 to "Method Not Allowed", 406 to "Not Acceptable", 408 to "Request Timeout",
            410 to "Gone", 429 to "Too Many Requests", 451 to "Unavailable For Legal Reasons",
            500 to "Internal Server Error", 502 to "Bad Gateway", 503 to "Service Unavailable",
            504 to "Gateway Timeout"
        )

    // ---- Errors, without the "Error: " that ToolOutcome.error adds ----

    fun badZone(zone: String) = "\"$zone\" is not a time zone. Use an IANA name such as Europe/Berlin."

    fun noNote(id: String) = "there is no note with id $id; find it with search_notes."

    const val APPEND_NEEDS_ID = "append needs note_id."
    const val TEXT_EMPTY = "text is empty."
    const val TEXT_TOO_LONG = "text is longer than 20000 characters."
    const val NOTE_TOO_LONG = "the note would be longer than 20000 characters; save the rest as a new note."
    const val TITLE_TOO_LONG = "title is longer than 100 characters."
    const val CONTENT_EMPTY = "content is empty."
    const val CONTENT_TOO_LONG = "content is longer than 200 characters; save one short fact per call."
    const val BAD_TYPE = "type must be one of fact, preference, person, goal, event, instruction."
}
