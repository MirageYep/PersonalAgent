package io.github.mirageyep.personalagent.feature.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NotesData(
    val loading: Boolean = true,
    val query: String = "",
    val notes: List<Note> = emptyList(),
    /** Any note exists, whatever the search. */
    val any: Boolean = false
)

/** The notes the user keeps, by hand or through `save_note` (PLAN §9.3.5). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NotesViewModel
@Inject
constructor(
    private val notes: NoteRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) : ViewModel() {
    private val query = MutableStateFlow("")

    val data: StateFlow<NotesData> =
        combine(
            query.flatMapLatest { q ->
                notes.observeNotes(SearchQuery.of(q)).flowOn(dispatcher).map { q to it }
            },
            notes.observeNotes()
        ) { (q, shown), all ->
            NotesData(loading = false, query = q, notes = shown, any = all.isNotEmpty())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesData())

    fun search(text: String) {
        query.value = text
    }

    suspend fun get(id: String): Note? = notes.get(id)

    /** A new note when [id] is null. A missing title comes from the text. */
    fun save(id: String?, title: String, body: String) = viewModelScope.launch {
        val text = body.take(Note.MAX_BODY_CHARS)
        val heading = title.replace(Regex("\\s+"), " ").trim().take(Note.MAX_TITLE_CHARS)
            .ifEmpty { EverydayToolExecutor.titleOf(text) }
        if (heading.isEmpty() && text.isBlank()) return@launch
        val now = clock.now()
        val existing = id?.let { notes.get(it) }
        notes.save(
            existing?.copy(title = heading, body = text, updatedAt = now)
                ?: Note(ids.newId(), heading, text, createdAt = now, updatedAt = now)
        )
    }

    fun delete(id: String, onDeleted: (Note) -> Unit) = viewModelScope.launch { notes.delete(id)?.let(onDeleted) }

    fun restore(note: Note) = viewModelScope.launch { notes.save(note) }
}
