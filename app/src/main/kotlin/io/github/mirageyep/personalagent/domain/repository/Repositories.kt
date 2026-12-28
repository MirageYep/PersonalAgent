package io.github.mirageyep.personalagent.domain.repository

import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.memory.LifePage
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCatalog
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.today.Brief
import io.github.mirageyep.personalagent.domain.usage.UsageStretch
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import kotlinx.coroutines.flow.Flow

interface ProviderRepository {
    fun observeProviders(): Flow<List<Provider>>

    suspend fun getProvider(id: String): Provider?

    /** Inserts or updates the provider row. Secrets are set separately. */
    suspend fun saveProvider(provider: Provider)

    /** Deletes the provider, its models (cascade) and its secrets. */
    suspend fun deleteProvider(id: String)

    /** Stores the API key encrypted; null or blank removes it. */
    suspend fun setApiKey(providerId: String, apiKey: String?)

    /** Stores a secret header value encrypted; null removes it. */
    suspend fun setSecretHeader(providerId: String, headerName: String, value: String?)

    suspend fun recordTestResult(providerId: String, result: ConnectionTestResult)

    /** The provider with its decrypted key and secret header values, for one call. Null if it does not exist. */
    suspend fun resolve(providerId: String): ResolvedProvider?

    /** Last four characters of the stored key, for masked display; null when none is stored or readable. */
    suspend fun apiKeyLast4(providerId: String): String?

    /** Names of secret headers that have a stored value. */
    suspend fun storedSecretHeaders(providerId: String): Set<String>

    /** Copies the key and secret header values to another provider (used by Duplicate). */
    suspend fun copySecrets(fromProviderId: String, toProviderId: String)
}

interface ModelRepository {
    fun observeModels(): Flow<List<ModelConfig>>

    fun observeModels(providerId: String): Flow<List<ModelConfig>>

    suspend fun getModel(id: String): ModelConfig?

    suspend fun findModel(providerId: String, modelId: String): ModelConfig?

    /**
     * Upserts by row id. A model whose (providerId, modelId) already exists under another row id is ignored,
     * so callers must reuse the id from [findModel] when refreshing.
     */
    suspend fun saveModels(models: List<ModelConfig>)

    suspend fun deleteModel(id: String)

    suspend fun setFavorite(id: String, favorite: Boolean)
}

interface ConversationRepository {
    fun observeConversations(archived: Boolean = false): Flow<List<Conversation>>

    fun observeConversation(id: String): Flow<Conversation?>

    suspend fun getConversation(id: String): Conversation?

    suspend fun saveConversation(conversation: Conversation)

    /** Atomic read-modify-write, safe against concurrent updates. Returns null when the conversation is gone. */
    suspend fun updateConversation(id: String, transform: (Conversation) -> Conversation): Conversation?

    suspend fun deleteConversation(id: String)

    /** All messages of a conversation (every branch), with parts, in insertion order. */
    fun observeMessages(conversationId: String): Flow<List<Message>>

    /** Inserts or replaces a message and its parts. */
    suspend fun saveMessage(message: Message)

    suspend fun deleteMessage(id: String)

    suspend fun nextSeq(conversationId: String): Int

    /**
     * What the user wrote since [since], oldest first: only the visible branch of each chat, without incognito chats,
     * chats whose persona uses no memory, and the prompts of scheduled tasks.
     */
    suspend fun writtenSince(since: Long): List<MessageHit>

    /**
     * The longest messages of the user from [from] until just before [until], with the same limits as [writtenSince],
     * and without chats that have coding tools.
     */
    suspend fun writtenBetween(from: Long, until: Long): List<MessageHit>

    suspend fun oldestMessageAt(): Long?

    /** When the user wrote last, in any chat, up to [until]. The prompts of scheduled tasks do not count. */
    suspend fun lastWrittenAt(until: Long): Long?

    /** Conversation id → start of the newest text on its active branch. */
    fun observePreviews(): Flow<Map<String, String>>

    /** Stored image files used by one conversation, or by all of them when [conversationId] is null. */
    suspend fun attachmentPaths(conversationId: String? = null): Set<String>

    /**
     * Marks messages left PENDING/STREAMING by a killed process as INTERRUPTED. Returns how many. Only messages
     * created before [createdBefore] count, so a reply started while the app launches is left alone.
     */
    suspend fun markInterrupted(createdBefore: Long): Int

    /** Moves the memory cursor of every conversation to its newest message. */
    suspend fun markAllLearned()

    /** Archives the chats of a scheduled task, except [keep], pinned ones and those the user answered. */
    suspend fun archiveUnanswered(taskId: String, keep: String)
}

/** Finds what was said (PLAN §9.6.3). */
interface SearchRepository {
    /** By title, the last used first. */
    suspend fun chats(query: SearchQuery): List<Conversation>

    /** Newest first, archived chats and other versions of an answer too, but never the prompts of scheduled tasks. */
    suspend fun messages(query: SearchQuery, limit: Int): List<MessageHit>
}

data class MessageHit(
    val conversationId: String,
    val messageId: String,
    val conversationTitle: String?,
    val archived: Boolean,
    val text: String,
    val at: Long
)

interface MemoryRepository {
    fun observeMemories(statuses: Set<MemoryStatus> = setOf(MemoryStatus.ACTIVE)): Flow<List<Memory>>

    suspend fun getMemory(id: String): Memory?

    suspend fun saveMemory(memory: Memory)

    suspend fun deleteMemory(id: String)

    suspend fun addEvent(event: MemoryEvent)

    suspend fun eventsFor(memoryId: String): List<MemoryEvent>

    /** Everything one run of tidying up changed, oldest first. */
    suspend fun eventsOfRun(runId: String): List<MemoryEvent>

    /** The events of the run of tidying up that began last, oldest first. */
    fun observeLastRun(): Flow<List<MemoryEvent>>

    /** Memories whose last change was that the user took a run's change back. */
    suspend fun takenBack(): Set<String>

    /** Memory changes that came from one conversation, oldest first. */
    fun observeEvents(conversationId: String): Flow<List<MemoryEvent>>

    /** Counts a use without changing the date of the memory. */
    suspend fun markUsed(ids: List<String>, at: Long)

    suspend fun deleteAll()
}

/** What a memory means, as numbers, for its text with [contentHash]. Not a data class: arrays have no equality. */
class MemoryVector(val memoryId: String, val contentHash: Int, val vector: FloatArray)

/** The vectors of one `MeaningModel.space` at a time. They go with their memory. */
interface VectorRepository {
    /** Memory id → hash of the text its vector was made from. */
    fun observeHashes(space: String): Flow<Map<String, Int>>

    suspend fun load(space: String): List<MemoryVector>

    /** Leaves out memories that were deleted meanwhile. */
    suspend fun save(space: String, vectors: List<MemoryVector>)

    suspend fun clear()
}

/** The Life map. Deleting a memory deletes the sentences that cite it, and all memories the whole map. */
interface LifeMapRepository {
    /** One page for each topic that has sentences; empty while no map was written. */
    fun observe(): Flow<List<LifePage>>

    /** The new map takes the place of the old one as a whole. */
    suspend fun replace(pages: List<LifePage>)
}

interface PersonaRepository {
    fun observePersonas(): Flow<List<Persona>>

    suspend fun getPersona(id: String): Persona?

    suspend fun savePersona(persona: Persona)

    suspend fun deletePersona(id: String)

    /** Inserts missing built-in personas; never overwrites user edits. */
    suspend fun ensureBuiltins()

    /** Restores a built-in persona to its original text. */
    suspend fun resetBuiltin(id: String)
}

interface ModeRepository {
    /** In the user's order. */
    fun observeModes(): Flow<List<ChatMode>>

    suspend fun getMode(id: String): ChatMode?

    suspend fun saveModes(modes: List<ChatMode>)

    suspend fun deleteMode(id: String)
}

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun update(transform: (AppSettings) -> AppSettings)
}

interface ProfileRepository {
    val profile: Flow<UserProfile>

    suspend fun update(transform: (UserProfile) -> UserProfile)
}

interface UsageRepository {
    suspend fun record(event: UsageEvent)

    /** When the first call was made; null before any. */
    fun observeFirst(): Flow<Long?>

    /** The calls of all [stretches] added up. A day can appear in two stretches. */
    fun observeSums(stretches: List<UsageStretch>): Flow<List<UsageSum>>

    /** The next calls of a time in order, at most [limit]: those behind [after], or the first ones. */
    suspend fun page(from: Long, until: Long, after: UsageEvent?, limit: Int): List<UsageEvent>
}

interface CatalogRepository {
    suspend fun presets(): PresetCatalog

    suspend fun models(): ModelCatalog
}

interface NoteRepository {
    /** Newest first; with a [query], only notes that have all of it. */
    fun observeNotes(query: SearchQuery? = null): Flow<List<Note>>

    suspend fun get(id: String): Note?

    suspend fun save(note: Note)

    /** Returns the deleted note, for Undo. */
    suspend fun delete(id: String): Note?

    /** Those with a word in the title first, then the newest. */
    suspend fun search(query: SearchQuery, limit: Int): List<Note>

    suspend fun newest(limit: Int): List<Note>

    suspend fun createdBetween(from: Long, until: Long): List<Note>
}

interface TaskRepository {
    /** In the order they were made. */
    fun observeTasks(): Flow<List<ScheduledTask>>

    suspend fun getTask(id: String): ScheduledTask?

    suspend fun saveTask(task: ScheduledTask)

    suspend fun deleteTask(id: String)
}

/** The sentences about today; only the newest are kept. */
interface BriefRepository {
    fun observe(): Flow<Brief?>

    suspend fun save(brief: Brief)
}

interface ReminderRepository {
    /** Reminders with one of [statuses], by due time. */
    fun observeReminders(statuses: Set<ReminderStatus>): Flow<List<Reminder>>

    /** The reminders one chat set, by due time. */
    fun observeForConversation(conversationId: String): Flow<List<Reminder>>

    suspend fun get(id: String): Reminder?

    suspend fun save(reminder: Reminder)

    /** By due time. */
    suspend fun withStatus(status: ReminderStatus): List<Reminder>

    suspend fun count(status: ReminderStatus): Int
}
