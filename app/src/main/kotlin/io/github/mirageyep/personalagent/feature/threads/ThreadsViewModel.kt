package io.github.mirageyep.personalagent.feature.threads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.journal.JournalState
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.threads.Snippets
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import io.github.mirageyep.personalagent.domain.threads.ThreadGroups
import io.github.mirageyep.personalagent.domain.threads.ThreadMarkdown
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ThreadGroupUi(val group: ThreadGroup, val threads: List<Conversation>)

data class SearchResults(val threads: List<Conversation> = emptyList(), val messages: List<MessageHit> = emptyList()) {
    val isEmpty: Boolean get() = threads.isEmpty() && messages.isEmpty()
}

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
    private val clock: Clock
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

    private val results: Flow<SearchResults?> =
        _query.flatMapLatest { raw ->
            val q = raw.trim()
            if (q.isEmpty()) {
                flowOf(null)
            } else {
                flow {
                    delay(SEARCH_DELAY_MS) // wait for a pause in typing
                    val titles =
                        conversations.search(q)
                            .filter { it.title.orEmpty().contains(q, ignoreCase = true) && !actions.isPending(it.id) }
                    val hits = conversations.searchMessages(q).filterNot { actions.isPending(it.conversationId) }
                    emit(SearchResults(titles, hits))
                }
            }
        }

    val state: StateFlow<ThreadsData> =
        combine(groups, conversations.observePreviews(), results, journal.state) { g, previews, r, j ->
            ThreadsData(false, j, g, previews.mapValues { Snippets.plain(it.value) }, r)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThreadsData())

    fun search(text: String) {
        _query.value = text
    }

    fun showArchived(show: Boolean) {
        _archived.value = show
    }

    /** [title] is for a journal that has to be made first. */
    fun openJournal(title: String, onReady: (id: String) -> Unit) = viewModelScope.launch {
        journal.open(title)?.let(onReady)
    }

    fun rename(id: String, title: String) = viewModelScope.launch { actions.rename(id, title) }

    fun setPinned(id: String, pinned: Boolean) = viewModelScope.launch { actions.setPinned(id, pinned) }

    fun setArchived(id: String, archived: Boolean) = viewModelScope.launch { actions.setArchived(id, archived) }

    fun delete(id: String, undoMs: Long) = actions.delete(id, undoMs)

    fun undoDelete(id: String) = actions.undoDelete(id)

    fun export(id: String, title: String, onReady: (fileName: String, text: String) -> Unit) = viewModelScope.launch {
        val text = actions.exportMarkdown(id) ?: return@launch
        onReady(ThreadMarkdown.fileName(title) + ".md", text)
    }

    private companion object {
        const val SEARCH_DELAY_MS = 200L
    }
}
