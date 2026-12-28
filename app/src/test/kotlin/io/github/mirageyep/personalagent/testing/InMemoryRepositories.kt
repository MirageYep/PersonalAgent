package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.memory.LifePage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelCatalog
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.repository.BriefRepository
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryVector
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.repository.VectorRepository
import io.github.mirageyep.personalagent.domain.today.Brief
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

// Plain in-memory repositories for virtual-time tests (Room runs on real threads).

class MemConversations : ConversationRepository {
    val conversations = MutableStateFlow<Map<String, Conversation>>(emptyMap())
    val messages = MutableStateFlow<Map<String, Message>>(emptyMap())

    /** Every saved version, in order. */
    val saves = mutableListOf<Message>()

    /** Returns true to reject a save, like a foreign key would. */
    var rejectSave: (Message) -> Boolean = { false }

    fun messagesOf(id: String) = messages.value.values.filter { it.conversationId == id }.sortedBy { it.seq }

    override fun observeConversations(archived: Boolean): Flow<List<Conversation>> =
        conversations.map { m -> m.values.filter { it.archived == archived }.sortedByDescending { it.lastMessageAt } }

    override fun observeConversation(id: String) = conversations.map { it[id] }

    override suspend fun getConversation(id: String) = conversations.value[id]

    override suspend fun saveConversation(conversation: Conversation) =
        conversations.update { it + (conversation.id to conversation) }

    override suspend fun updateConversation(id: String, transform: (Conversation) -> Conversation): Conversation? {
        val updated = conversations.value[id]?.let(transform) ?: return null
        saveConversation(updated)
        return updated
    }

    override suspend fun deleteConversation(id: String) {
        conversations.update { it - id }
        messages.update { m -> m.filterValues { it.conversationId != id } }
    }

    override fun observeMessages(conversationId: String) = messages.map { messagesOf(conversationId) }

    override suspend fun saveMessage(message: Message) {
        if (rejectSave(message)) error("FOREIGN KEY constraint failed")
        saves += message
        messages.update { it + (message.id to message) }
    }

    /** Cascades to descendants, like the foreign key. */
    override suspend fun deleteMessage(id: String) =
        messages.update { it - ThreadPath.descendants(it.values.toList(), id) }

    override suspend fun nextSeq(conversationId: String) = (messagesOf(conversationId).maxOfOrNull { it.seq } ?: -1) + 1

    override suspend fun search(query: String): List<Conversation> = emptyList()

    override suspend fun searchMessages(query: String, limit: Int): List<MessageHit> = emptyList()

    override suspend fun lastWrittenAt(until: Long): Long? = conversations.value.values.flatMap { c ->
        messagesOf(c.id).filter { it.role == MessageRole.USER && it.taskId == null }
    }.map { it.createdAt }.filter { it <= until }.maxOrNull()

    /** It does not know what memory a persona uses. */
    override suspend fun writtenBetween(from: Long, until: Long): List<MessageHit> =
        writtenSince(from).filter { it.at < until && conversations.value[it.conversationId]?.toolsEnabled != true }

    override suspend fun oldestMessageAt(): Long? = messages.value.values.minOfOrNull { it.createdAt }

    override suspend fun writtenSince(since: Long): List<MessageHit> =
        conversations.value.values.filter { !it.incognito }.flatMap { c ->
            ThreadPath.compute(messagesOf(c.id), c.activeLeafId)
                .filter { it.role == MessageRole.USER && it.createdAt >= since && it.taskId == null }
                .map { MessageHit(c.id, it.id, c.title, c.archived, it.text(), it.createdAt) }
        }.sortedBy { it.at }

    override fun observePreviews(): Flow<Map<String, String>> = MutableStateFlow(emptyMap())

    override suspend fun attachmentPaths(conversationId: String?): Set<String> =
        messages.value.values.filter { conversationId == null || it.conversationId == conversationId }
            .flatMap { m -> m.parts.mapNotNull { it.localPath } }.toSet()

    override suspend fun markAllLearned() = conversations.update { all ->
        all.mapValues { (id, c) ->
            c.copy(
                memoryCursorMessageId = messages.value.values.filter {
                    it.conversationId == id
                }.maxByOrNull { it.seq }?.id
            )
        }
    }

    override suspend fun markInterrupted(createdBefore: Long): Int = 0

    override suspend fun archiveUnanswered(taskId: String, keep: String) = conversations.update { all ->
        all.mapValues { (id, c) ->
            val answered = messagesOf(id).any { it.role == MessageRole.USER && it.taskId == null }
            if (c.taskId != taskId || id == keep || c.pinned || answered) c else c.copy(archived = true)
        }
    }
}

class MemSettings(initial: AppSettings = AppSettings()) : SettingsRepository {
    override val settings = MutableStateFlow(initial)

    override suspend fun update(transform: (AppSettings) -> AppSettings) = settings.update(transform)
}

class MemProfile(initial: UserProfile = UserProfile()) : ProfileRepository {
    override val profile = MutableStateFlow(initial)

    override suspend fun update(transform: (UserProfile) -> UserProfile) = profile.update(transform)
}

class MemProviders(vararg initial: Provider) : ProviderRepository {
    val rows = MutableStateFlow(initial.toList())

    override fun observeProviders() = rows

    override suspend fun getProvider(id: String) = rows.value.firstOrNull { it.id == id }

    override suspend fun resolve(providerId: String) = getProvider(providerId)?.let {
        ResolvedProvider(it, "sk-test-1")
    }

    override suspend fun saveProvider(provider: Provider) = rows.update { l ->
        l.filter { it.id != provider.id } + provider
    }

    override suspend fun deleteProvider(id: String) = rows.update { l -> l.filter { it.id != id } }

    override suspend fun setApiKey(providerId: String, apiKey: String?) = Unit

    override suspend fun setSecretHeader(providerId: String, headerName: String, value: String?) = Unit

    override suspend fun recordTestResult(providerId: String, result: ConnectionTestResult) = rows.update { l ->
        l.map { if (it.id == providerId) it.copy(lastTest = result) else it }
    }

    override suspend fun apiKeyLast4(providerId: String): String? = null

    override suspend fun storedSecretHeaders(providerId: String): Set<String> = emptySet()

    override suspend fun copySecrets(fromProviderId: String, toProviderId: String) = Unit
}

class MemModels(vararg initial: ModelConfig) : ModelRepository {
    val rows = MutableStateFlow(initial.toList())

    override fun observeModels() = rows

    override fun observeModels(providerId: String) = rows.map { l -> l.filter { it.providerId == providerId } }

    override suspend fun getModel(id: String) = rows.value.firstOrNull { it.id == id }

    override suspend fun findModel(providerId: String, modelId: String) =
        rows.value.firstOrNull { it.providerId == providerId && it.modelId == modelId }

    override suspend fun saveModels(models: List<ModelConfig>) = rows.update { l ->
        l.filter { old -> models.none { it.id == old.id } } + models
    }

    override suspend fun deleteModel(id: String) = rows.update { l -> l.filter { it.id != id } }

    override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
}

class MemPersonas(initial: List<Persona>) : PersonaRepository {
    private val rows = MutableStateFlow(initial)

    override fun observePersonas() = rows

    override suspend fun getPersona(id: String) = rows.value.firstOrNull { it.id == id }

    override suspend fun savePersona(persona: Persona) = rows.update { l -> l.filter { it.id != persona.id } + persona }

    override suspend fun deletePersona(id: String) = rows.update { l -> l.filter { it.id != id } }

    override suspend fun ensureBuiltins() = Unit

    override suspend fun resetBuiltin(id: String) = Unit
}

class MemModes(vararg initial: ChatMode) : ModeRepository {
    val rows = MutableStateFlow(initial.toList())

    /** How long [getMode] takes. */
    var lookupMs = 0L

    override fun observeModes() = rows.map { l -> l.sortedWith(compareBy({ it.sortOrder }, { it.createdAt })) }

    override suspend fun getMode(id: String): ChatMode? {
        delay(lookupMs)
        return rows.value.firstOrNull { it.id == id }
    }

    override suspend fun saveModes(modes: List<ChatMode>) = rows.update { l ->
        l.filter { old -> modes.none { it.id == old.id } } + modes
    }

    override suspend fun deleteMode(id: String) = rows.update { l -> l.filter { it.id != id } }
}

class MemCatalog(private val presets: PresetCatalog = PresetCatalog(1, "test", emptyList())) : CatalogRepository {
    override suspend fun presets() = presets

    override suspend fun models() = ModelCatalog(1, "test", emptyList())
}

fun testProvider(id: String = "p1", name: String = "Anthropic", presetId: String? = null, enabled: Boolean = true) =
    Provider(
        id = id,
        name = name,
        presetId = presetId,
        apiFormat = ApiFormat.ANTHROPIC_MESSAGES,
        baseUrl = "https://api.anthropic.com",
        authScheme = AuthScheme.X_API_KEY,
        authHeaderName = null,
        headers = emptyList(),
        options = ProviderOptions(),
        extraBody = null,
        enabled = enabled,
        sortOrder = 0,
        hasApiKey = true,
        lastTest = null,
        createdAt = 0,
        updatedAt = 0
    )

fun testModel(
    id: String = "m1",
    providerId: String = "p1",
    modelId: String = "claude-sonnet-5-5",
    displayName: String = "Claude Sonnet 5.5",
    capabilities: ModelCapabilities = ModelCapabilities(),
    contextWindow: Int? = 1_000_000,
    maxOutputTokens: Int? = 128_000,
    pricing: ModelPricing? = ModelPricing(2.0, 10.0),
    defaults: GenerationDefaults = GenerationDefaults(),
    enabled: Boolean = true
) = ModelConfig(
    id = id,
    providerId = providerId,
    modelId = modelId,
    displayName = displayName,
    capabilities = capabilities,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    pricing = pricing,
    defaults = defaults,
    favorite = false,
    enabled = enabled,
    source = ModelSource.PRESET,
    sortOrder = 0,
    createdAt = 0,
    updatedAt = 0
)

fun testMode(
    id: String,
    personaId: String? = null,
    modelRef: String? = null,
    effort: ReasoningEffort? = null,
    name: String = id,
    sortOrder: Int = 0
) = ChatMode(id, name, personaId, modelRef, effort, sortOrder, createdAt = 0, updatedAt = 0)

/** True once a reply reached a final state. */
val Message.isFinal: Boolean get() = status != MessageStatus.STREAMING && status != MessageStatus.PENDING

class FakeAttachmentStore : AttachmentStore {
    val deleted = mutableListOf<String>()

    /** Paths that cannot be read any more. */
    val missing = mutableSetOf<String>()

    override suspend fun import(uri: String): Attachment? =
        if ("bad" in uri) null else Attachment(uri.substringAfterLast('/') + ".jpg", "image/jpeg", 4, 3)

    override suspend fun readBase64(path: String): String? = if (path in missing) null else "b64:$path"

    override fun absolutePath(path: String) = "/files/$path"

    override suspend fun delete(paths: Collection<String>) {
        deleted += paths
    }

    override suspend fun copyTo(path: String, out: OutputStream): Boolean {
        out.write("jpeg:$path".toByteArray())
        return path !in missing
    }

    override suspend fun addFile(path: String, input: InputStream, maxBytes: Long) = true

    override suspend fun deleteUnused(used: Set<String>, olderThan: Long) = 0
}

/** Every day at 07:30. */
fun testTask(id: String = "task") = ScheduledTask(
    id = id,
    name = "Morning news",
    prompt = "Find three good pieces of news.",
    schedule = "weekly 1234567 07:30",
    createdAt = 1,
    updatedAt = 1
)

class MemTasks(vararg initial: ScheduledTask) : TaskRepository {
    val rows = MutableStateFlow(initial.toList())

    override fun observeTasks() = rows.map { l -> l.sortedBy { it.createdAt } }

    override suspend fun getTask(id: String) = rows.value.firstOrNull { it.id == id }

    override suspend fun saveTask(task: ScheduledTask) = rows.update { l -> l.filter { it.id != task.id } + task }

    override suspend fun deleteTask(id: String) = rows.update { l -> l.filter { it.id != id } }
}

fun testConversation(id: String, at: Long, title: String? = id) = Conversation(
    id = id,
    title = title,
    titleSource = TitleSource.AUTO,
    personaId = null,
    modelOverrideRef = null,
    effortOverride = null,
    activeLeafId = null,
    pinned = false,
    archived = false,
    incognito = false,
    memoryCursorMessageId = null,
    createdAt = at,
    updatedAt = at,
    lastMessageAt = at
)

/** With [memories], vectors go with their memory as in the database. */
class MemVectors(private val memories: MemMemories? = null) : VectorRepository {
    val rows = MutableStateFlow<Map<String, List<MemoryVector>>>(emptyMap())

    private fun of(all: Map<String, List<MemoryVector>>, space: String) =
        all[space].orEmpty().filter { memories == null || it.memoryId in memories.rows.value }

    override fun observeHashes(space: String) =
        rows.map { all -> of(all, space).associate { it.memoryId to it.contentHash } }

    override suspend fun load(space: String) = of(rows.value, space)

    override suspend fun save(space: String, vectors: List<MemoryVector>) = rows.update { all ->
        val ids = vectors.map { it.memoryId }
        all + (space to all[space].orEmpty().filter { it.memoryId !in ids } + vectors)
    }

    override suspend fun clear() {
        rows.value = emptyMap()
    }
}

class MemMemories(vararg initial: Memory) : MemoryRepository {
    val rows = MutableStateFlow(initial.associateBy { it.id })
    val events = MutableStateFlow<List<MemoryEvent>>(emptyList())
    val active get() = rows.value.values.filter { it.status == MemoryStatus.ACTIVE }

    override fun observeMemories(statuses: Set<MemoryStatus>) = rows.map { r ->
        r.values.filter { it.status in statuses }
            .sortedWith(compareByDescending<Memory> { it.pinned }.thenByDescending { it.updatedAt })
    }

    override suspend fun getMemory(id: String) = rows.value[id]

    /** Links behave as in the database: one to a memory that is gone is null. */
    override suspend fun saveMemory(memory: Memory) = rows.update { r ->
        r + (memory.id to memory.copy(supersededById = memory.supersededById?.takeIf { it in r }))
    }

    override suspend fun deleteMemory(id: String) {
        rows.update { r ->
            (r - id).mapValues { (_, m) -> if (m.supersededById == id) m.copy(supersededById = null) else m }
        }
        events.update { e -> e.filter { it.memoryId != id } }
    }

    override suspend fun addEvent(event: MemoryEvent) = events.update { it + event }

    override suspend fun eventsFor(memoryId: String) = events.value.filter { it.memoryId == memoryId }

    override suspend fun eventsOfRun(runId: String) = events.value.filter { it.runId == runId }

    override fun observeLastRun() = events.map { all ->
        val last = all.filter { it.runId != null }.distinctBy { it.runId }.maxByOrNull { it.at }
        all.filter { last != null && it.runId == last.runId }
    }

    override suspend fun takenBack() = events.value.groupBy { it.memoryId }
        .filterValues { it.last().action == MemoryAction.RESTORED && it.last().runId != null }.keys

    override fun observeEvents(conversationId: String) =
        events.map { e -> e.filter { it.conversationId == conversationId } }

    override suspend fun markUsed(ids: List<String>, at: Long) = rows.update { r ->
        r.mapValues { (id, m) -> if (id in ids) m.copy(useCount = m.useCount + 1, lastUsedAt = at) else m }
    }

    override suspend fun search(query: String) = rows.value.values.filter { it.content.contains(query, true) }

    override suspend fun deleteAll() {
        rows.value = emptyMap()
        events.value = emptyList()
    }
}

fun testMemory(
    id: String,
    content: String,
    type: MemoryType = MemoryType.FACT,
    importance: Int = 3,
    status: MemoryStatus = MemoryStatus.ACTIVE,
    pinned: Boolean = false,
    at: Long = 0
) = Memory(
    id = id,
    content = content,
    type = type,
    importance = importance,
    status = status,
    pinned = pinned,
    source = MemorySource.EXTRACTED,
    createdAt = at,
    updatedAt = at
)

class MemNotes(vararg initial: Note) : NoteRepository {
    val rows = MutableStateFlow(initial.associateBy { it.id })

    private fun newestFirst(list: Collection<Note>) = list.sortedByDescending { it.updatedAt }

    override fun observeNotes(query: String) = rows.map { r ->
        newestFirst(r.values.filter { query.isBlank() || it.matches(query.trim()) })
    }

    override suspend fun get(id: String) = rows.value[id]

    override suspend fun save(note: Note) = rows.update { it + (note.id to note) }

    override suspend fun delete(id: String): Note? = rows.value[id]?.also { rows.update { r -> r - id } }

    override suspend fun search(term: String, limit: Int) =
        newestFirst(rows.value.values.filter { term.isBlank() || it.matches(term.trim()) }).take(limit)

    override suspend fun createdBetween(from: Long, until: Long) =
        rows.value.values.filter { it.createdAt in from until until }.sortedBy { it.createdAt }

    override suspend fun newest(limit: Int) = newestFirst(rows.value.values).take(limit)

    private fun Note.matches(q: String) = title.contains(q, ignoreCase = true) || body.contains(q, ignoreCase = true)
}

class MemLifeMap : LifeMapRepository {
    val pages = MutableStateFlow<List<LifePage>>(emptyList())

    override fun observe() = pages

    override suspend fun replace(pages: List<LifePage>) {
        this.pages.value = pages
    }
}

class MemBriefs : BriefRepository {
    val row = MutableStateFlow<Brief?>(null)

    override fun observe() = row

    override suspend fun save(brief: Brief) {
        row.value = brief
    }
}
