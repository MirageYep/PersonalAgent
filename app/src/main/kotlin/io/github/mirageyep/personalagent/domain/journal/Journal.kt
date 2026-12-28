package io.github.mirageyep.personalagent.domain.journal

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Whether there is a journal, and its chat; null when that was deleted and the next opening makes a new one. */
data class JournalState(val on: Boolean = false, val chat: Conversation? = null)

/**
 * One chat for all days (PLAN §9.5.3). It is a chat like any other: a switch makes it, and only the settings know which
 * one it is ([AppSettings.isJournal]).
 */
@Singleton
class Journal
@Inject
constructor(
    private val settings: SettingsRepository,
    private val conversations: ConversationRepository,
    private val threads: ThreadActions,
    private val clock: Clock,
    private val ids: IdGenerator
) {
    private val lock = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<JournalState> =
        settings.settings.map { it.journal to it.journalId }.distinctUntilChanged().flatMapLatest { (on, id) ->
            when {
                !on -> flowOf(JournalState())
                id == null -> flowOf(JournalState(true))
                else -> threads.observeChat(id).map { JournalState(true, it) }
            }
        }

    /**
     * Turning it on makes the chat, or takes the one it had before. Turned off, that is an ordinary chat; one without
     * messages goes.
     */
    suspend fun setOn(on: Boolean, title: String) = locked {
        settings.update { it.copy(journal = on) }
        if (on) {
            chat(title)
        } else {
            val id = settings.settings.first().journalId
            if (id != null && conversations.observeMessages(id).first().isEmpty()) {
                conversations.deleteConversation(id)
                settings.update { it.copy(journalId = null) }
            }
        }
    }

    /** The id of its chat, which is made when there is none. Null while the journal is off. */
    suspend fun open(title: String): String? = locked {
        if (settings.settings.first().journal) chat(title) else null
    }

    private suspend fun chat(title: String): String {
        val s = settings.settings.first()
        // One that is about to be deleted stays an ordinary chat if the user brings it back later.
        s.journalId?.takeIf { !threads.isPending(it) && conversations.getConversation(it) != null }?.let { return it }
        val now = clock.now()
        val chat =
            Conversation(
                id = ids.newId(),
                title = title,
                titleSource = TitleSource.USER,
                personaId = BuiltinPersonas.JOURNAL_ID,
                modelOverrideRef = null,
                effortOverride = null,
                activeLeafId = null,
                pinned = false,
                archived = false,
                incognito = s.incognitoDefault,
                memoryCursorMessageId = null,
                createdAt = now,
                updatedAt = now,
                lastMessageAt = null
            )
        conversations.saveConversation(chat)
        settings.update { it.copy(journalId = chat.id) }
        return chat.id
    }

    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(NonCancellable) { lock.withLock { block() } }
}
