package io.github.mirageyep.personalagent.feature.threads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.journal.JournalState
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.repository.SearchRepository
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.threads.Snippets
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.threads.ThreadDetails
import io.github.mirageyep.personalagent.domain.threads.ThreadDetailsReader
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import io.github.mirageyep.personalagent.domain.threads.ThreadGroups
import io.github.mirageyep.personalagent.domain.threads.ThreadMarkdown
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ThreadGroupUi(val group: ThreadGroup, val threads: List<Conversation>)

/** [marks] are the places in the title. */
data class FoundThread(val thread: Conversation, val marks: List<IntRange>)

data class FoundNote(
    val id: String,
    val title: String,
    val marks: List<IntRange>,
    val excerpt: Snippets.Excerpt,
    val at: Long
)

data class FoundMessage(
    val conversationId: String,
    val messageId: String,
    val title: String?,
    val excerpt: Snippets.Excerpt,
    val at: Long
)

/** What a search found, with the marks of the query it was made for. */
data class SearchResults(
    val query: SearchQuery,
    val typed: String,
    val threads: List<FoundThread> = emptyList(),
    val notes: List<FoundNote> = emptyList(),
    val messages: List<FoundMessage> = emptyList(),
    /** There are older messages that are not in [messages]. */
    val more: Boolean = false
)

data class ThreadsData(
    val loading: Boolean = true,
    val journal: JournalState = JournalState(),
    /** Without the journal. */
    val groups: List<ThreadGroupUi> = emptyList(),
    /** Conversation id → plain text of its last message. */
    val previews: Map<String, String> = emptyMap(),
    /** Null while not searching. */
    val results: SearchResults? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ThreadsViewModel
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val actions: ThreadActions,
    private val journal: Journal,
    private val search: SearchRepository,
    private val notes: NoteRepository,
    private val reader: ThreadDetailsReader,
    private val clock: Clock,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) : ViewModel() {
    private val _archived = MutableStateFlow(false)
    val archived: StateFlow<Boolean> = _archived.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val groups =
        combine(_archived.flatMapLatest { actions.observe(it) }, journal.state) { list, j ->
            ThreadGroups.of(
                list.filter {
                    it.id != j.chat?.id
                },
                clock.now(),
                ZoneId.systemDefault()
            ).map { (g, c) -> ThreadGroupUi(g, c) }
        }

    /** Counts what was changed here, so that a search shows it too. */
    private val changes = MutableStateFlow(0)

    private val results: Flow<SearchResults?> =
        combine(_query, changes) { typed, _ -> typed }.flatMapLatest { typed ->
            val query = SearchQuery.of(typed)
            if (query == null) {
                flowOf(null)
            } else {
                flow {
                    delay(SEARCH_DELAY_MS) // wait for a pause in typing
                    emit(find(query, typed.trim()))
                }.flowOn(dispatcher)
            }
        }

    /** Excerpts are made here and not on the screen: they read whole messages. */
    private suspend fun find(query: SearchQuery, typed: String): SearchResults {
        val messages = search.messages(query, MAX_MESSAGES + 1)
        return SearchResults(
            query,
            typed,
            threads =
                search.chats(query).filterNot { actions.isPending(it.id) }
                    .map { FoundThread(it, query.marks(it.title.orEmpty())) },
            notes =
                notes.search(query, Int.MAX_VALUE).map {
                    FoundNote(it.id, it.title, query.marks(it.title), Snippets.around(it.body, query), it.updatedAt)
                },
            messages =
                messages.take(MAX_MESSAGES).filterNot { actions.isPending(it.conversationId) }.map {
                    FoundMessage(
                        it.conversationId,
                        it.messageId,
                        it.conversationTitle,
                        Snippets.around(it.text, query),
                        it.at
                    )
                },
            more = messages.size > MAX_MESSAGES
        )
    }

    val state: StateFlow<ThreadsData> =
        combine(groups, conversations.observePreviews(), results, journal.state) { g, previews, r, j ->
            ThreadsData(false, j, g, previews.mapValues { Snippets.plain(it.value) }, r)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThreadsData())

    private val managed = MutableStateFlow<String?>(null)

    /** The chat that is being managed. What was last known of it stays until [manage] ends it, also when it is deleted. */
    val details: StateFlow<ThreadDetails?> =
        managed.flatMapLatest { id -> if (id == null) flowOf(null) else reader.observe(id).filterNotNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Opens the details of a chat; null closes them. */
    fun manage(id: String?) {
        managed.value = id
    }

    fun search(text: String) {
        _query.value = text
    }

    fun showArchived(show: Boolean) {
        _archived.value = show
    }

    /** As in a new app: this view model lives as long as the window, also when everything was deleted. */
    fun reset() {
        search("")
        showArchived(false)
        manage(null)
    }

    /** [title] is for a journal that has to be made first. */
    fun openJournal(title: String, onReady: (id: String) -> Unit) = viewModelScope.launch {
        journal.open(title)?.let(onReady)
    }

    fun rename(id: String, title: String) = viewModelScope.launch {
        actions.rename(id, title)
        changed()
    }

    fun setPinned(id: String, pinned: Boolean) = viewModelScope.launch { actions.setPinned(id, pinned) }

    fun setArchived(id: String, archived: Boolean) = viewModelScope.launch { actions.setArchived(id, archived) }

    fun delete(id: String, undoMs: Long) {
        actions.delete(id, undoMs)
        changed()
    }

    fun undoDelete(id: String) {
        actions.undoDelete(id)
        changed()
    }

    private fun changed() = changes.update { it + 1 }

    fun export(id: String, title: String, onReady: (fileName: String, text: String) -> Unit) = viewModelScope.launch {
        val text = actions.exportMarkdown(id) ?: return@launch
        onReady(ThreadMarkdown.fileName(title) + ".md", text)
    }

    companion object {
        const val MAX_MESSAGES = 100
        private const val SEARCH_DELAY_MS = 200L
    }
}
