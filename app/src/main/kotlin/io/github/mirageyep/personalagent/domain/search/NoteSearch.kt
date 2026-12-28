package io.github.mirageyep.personalagent.domain.search

import io.github.mirageyep.personalagent.domain.model.Note

/** Notes are few, so the middle of a word always counts. */
object NoteSearch {
    fun matches(note: Note, query: SearchQuery): Boolean =
        query.find(SearchText.plain(note.title) + "\n" + SearchText.plain(note.body)) != null

    /** Those with a word in the title first, each group in the order of [notes]. */
    fun find(notes: List<Note>, query: SearchQuery, limit: Int): List<Note> =
        notes.filter { matches(it, query) }.sortedByDescending { query.marks(it.title).isNotEmpty() }.take(limit)
}
