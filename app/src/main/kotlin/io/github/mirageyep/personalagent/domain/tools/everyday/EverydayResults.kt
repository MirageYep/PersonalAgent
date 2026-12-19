package io.github.mirageyep.personalagent.domain.tools.everyday

import io.github.mirageyep.personalagent.domain.model.Note
import java.time.ZoneId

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
