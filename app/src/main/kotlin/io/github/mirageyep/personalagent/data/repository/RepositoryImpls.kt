package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.security.SecretNames
import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.core.security.SecretValue
import io.github.mirageyep.personalagent.data.db.dao.ConversationDao
import io.github.mirageyep.personalagent.data.db.dao.MemoryDao
import io.github.mirageyep.personalagent.data.db.dao.MessageDao
import io.github.mirageyep.personalagent.data.db.dao.MessageHitRow
import io.github.mirageyep.personalagent.data.db.dao.ModelDao
import io.github.mirageyep.personalagent.data.db.dao.PersonaDao
import io.github.mirageyep.personalagent.data.db.dao.ProviderDao
import io.github.mirageyep.personalagent.data.db.dao.UsageDao
import io.github.mirageyep.personalagent.data.db.dao.likeContains
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.usage.UsageStretch
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ProviderRepositoryImpl
@Inject
constructor(
    private val dao: ProviderDao,
    private val secrets: SecretStore,
    private val clock: Clock
) : ProviderRepository {
    override fun observeProviders(): Flow<List<Provider>> =
        combine(dao.observeAll(), secrets.observeNames()) { rows, names ->
            rows.map { it.toDomain(hasApiKey = SecretNames.providerKey(it.id) in names) }
        }

    override suspend fun getProvider(id: String): Provider? {
        val row = dao.get(id) ?: return null
        return row.toDomain(hasApiKey = SecretNames.providerKey(id) in secrets.observeNames().first())
    }

    override suspend fun saveProvider(provider: Provider) = dao.upsert(provider.toEntity())

    override suspend fun deleteProvider(id: String) {
        dao.delete(id)
        val prefixes = SecretNames.providerPrefix(id)
        secrets.observeNames().first().filter { name ->
            prefixes.any(name::startsWith)
        }.forEach { secrets.remove(it) }
    }

    override suspend fun setApiKey(providerId: String, apiKey: String?) {
        val name = SecretNames.providerKey(providerId)
        if (apiKey.isNullOrBlank()) secrets.remove(name) else secrets.put(name, apiKey.trim())
    }

    override suspend fun setSecretHeader(providerId: String, headerName: String, value: String?) {
        val name = SecretNames.header(providerId, headerName)
        if (value.isNullOrEmpty()) secrets.remove(name) else secrets.put(name, value)
    }

    override suspend fun recordTestResult(providerId: String, result: ConnectionTestResult) =
        dao.updateTest(providerId, result.status, result.latencyMs, result.at, result.message, result.modelsFound)

    override suspend fun resolve(providerId: String): ResolvedProvider? {
        val provider = getProvider(providerId) ?: return null
        val key = secrets.get(SecretNames.providerKey(providerId))
        val headers =
            provider.headers.filter { it.secret }.mapNotNull { h ->
                (secrets.get(SecretNames.header(providerId, h.name)) as? SecretValue.Present)?.let {
                    h.name to it.value
                }
            }.toMap()
        return ResolvedProvider(
            provider = provider,
            apiKey = (key as? SecretValue.Present)?.value,
            secretHeaders = headers,
            keyUnavailable = key == SecretValue.Unavailable
        )
    }

    override suspend fun apiKeyLast4(providerId: String): String? =
        (secrets.get(SecretNames.providerKey(providerId)) as? SecretValue.Present)?.value?.takeLast(4)

    override suspend fun storedSecretHeaders(providerId: String): Set<String> {
        val prefix = SecretNames.header(providerId, "")
        return secrets.observeNames().first().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
    }

    override suspend fun copySecrets(fromProviderId: String, toProviderId: String) {
        (secrets.get(SecretNames.providerKey(fromProviderId)) as? SecretValue.Present)?.let {
            secrets.put(SecretNames.providerKey(toProviderId), it.value)
        }
        for (name in storedSecretHeaders(fromProviderId)) {
            (secrets.get(SecretNames.header(fromProviderId, name)) as? SecretValue.Present)?.let {
                secrets.put(SecretNames.header(toProviderId, name), it.value)
            }
        }
    }
}

class ModelRepositoryImpl
@Inject
constructor(private val dao: ModelDao, private val clock: Clock) :
    ModelRepository {
    override fun observeModels(): Flow<List<ModelConfig>> = dao.observeAll().map { rows ->
        rows.map { it.toDomain() }
    }

    override fun observeModels(providerId: String): Flow<List<ModelConfig>> =
        dao.observeByProvider(providerId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getModel(id: String) = dao.get(id)?.toDomain()

    override suspend fun findModel(providerId: String, modelId: String) = dao.find(providerId, modelId)?.toDomain()

    override suspend fun saveModels(models: List<ModelConfig>) = dao.upsertAll(models.map { it.toEntity() })

    override suspend fun deleteModel(id: String) = dao.delete(id)

    override suspend fun setFavorite(id: String, favorite: Boolean) = dao.setFavorite(id, favorite, clock.now())
}

class ConversationRepositoryImpl
@Inject
constructor(
    private val conversations: ConversationDao,
    private val messages: MessageDao
) : ConversationRepository {
    override fun observeConversations(archived: Boolean) =
        conversations.observeList(archived).map { rows -> rows.map { it.toDomain() } }

    override fun observeConversation(id: String) = conversations.observe(id).map { it?.toDomain() }

    override suspend fun getConversation(id: String) = conversations.get(id)?.toDomain()

    /** Serializes conversation writes: the reply, the title job and the user may all update a row at once. */
    private val writes = Mutex()

    override suspend fun saveConversation(conversation: Conversation) = writes.withLock { write(conversation) }

    override suspend fun updateConversation(id: String, transform: (Conversation) -> Conversation): Conversation? =
        writes.withLock { getConversation(id)?.let(transform)?.also { write(it) } }

    private suspend fun write(conversation: Conversation) = conversations.save(conversation.toEntity())

    override suspend fun deleteConversation(id: String) = conversations.delete(id)

    override fun observeMessages(conversationId: String): Flow<List<Message>> =
        messages.observeForConversation(conversationId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun saveMessage(message: Message) =
        messages.save(message.toEntity(), message.parts.map { it.copy(messageId = message.id).toEntity() })

    override suspend fun deleteMessage(id: String) = messages.delete(id)

    override suspend fun nextSeq(conversationId: String) = messages.nextSeq(conversationId)

    override suspend fun search(query: String): List<Conversation> {
        if (query.isBlank()) return emptyList()
        return conversations.search(likeContains(query.trim())).map { it.toDomain() }
    }

    override suspend fun searchMessages(query: String, limit: Int): List<MessageHit> {
        if (query.isBlank()) return emptyList()
        return conversations.searchMessages(likeContains(query.trim()), limit).map(::hit)
    }

    override suspend fun writtenSince(since: Long) = conversations.writtenSince(since).map(::hit)

    override suspend fun writtenBetween(from: Long, until: Long): List<MessageHit> {
        val rows = conversations.longestBetween(from, until)
        if (rows.isEmpty()) return emptyList()
        val chats = rows.map { it.conversationId }.distinct()
        val visible = conversations.visibleOf(chats, rows.map { it.messageId }, from).toSet()
        return rows.filter { it.messageId in visible }.map(::hit)
    }

    override suspend fun oldestMessageAt() = conversations.oldestMessageAt()

    override suspend fun lastWrittenAt(until: Long) = conversations.lastWrittenAt(until)

    private fun hit(row: MessageHitRow) =
        MessageHit(row.conversationId, row.messageId, row.conversationTitle, row.archived, row.text.orEmpty(), row.at)

    override fun observePreviews(): Flow<Map<String, String>> = conversations.observePreviews().map { rows ->
        rows.mapNotNull { r -> r.text?.let { r.conversationId to it } }.toMap()
    }.distinctUntilChanged()

    override suspend fun attachmentPaths(conversationId: String?) =
        conversations.attachmentPaths(conversationId).toSet()

    override suspend fun markInterrupted(createdBefore: Long): Int = messages.updateStatuses(
        listOf(MessageStatus.PENDING, MessageStatus.STREAMING),
        MessageStatus.INTERRUPTED,
        createdBefore
    )

    override suspend fun markAllLearned() = conversations.markAllLearned()

    override suspend fun archiveUnanswered(taskId: String, keep: String) =
        writes.withLock { conversations.archiveUnanswered(taskId, keep) }
}

class MemoryRepositoryImpl
@Inject
constructor(private val dao: MemoryDao) : MemoryRepository {
    override fun observeMemories(statuses: Set<MemoryStatus>) =
        dao.observeByStatus(statuses.toList()).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getMemory(id: String) = dao.get(id)?.toDomain()

    override suspend fun saveMemory(memory: Memory) = dao.save(memory.toEntity())

    override suspend fun deleteMemory(id: String) = dao.delete(id)

    override suspend fun addEvent(event: MemoryEvent) = dao.insertEvent(event.toEntity())

    override fun observeEvents(conversationId: String) =
        dao.observeEvents(conversationId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun markUsed(ids: List<String>, at: Long) = dao.markUsed(ids, at)

    override suspend fun eventsFor(memoryId: String) = dao.events(memoryId).map { it.toDomain() }

    override suspend fun eventsOfRun(runId: String) = dao.eventsOfRun(runId).map { it.toDomain() }

    override fun observeLastRun() = dao.observeLastRun().map { rows -> rows.map { it.toDomain() } }

    override suspend fun takenBack() = dao.takenBack().toSet()

    override suspend fun search(query: String): List<Memory> {
        if (query.isBlank()) return emptyList()
        return dao.search(likeContains(query.trim())).map { it.toDomain() }
    }

    override suspend fun deleteAll() = dao.deleteAll()
}

class PersonaRepositoryImpl
@Inject
constructor(private val dao: PersonaDao, private val clock: Clock) :
    PersonaRepository {
    override fun observePersonas(): Flow<List<Persona>> = dao.observeAll().map { rows ->
        rows.map { it.toDomain() }
    }

    override suspend fun getPersona(id: String) = dao.get(id)?.toDomain()

    override suspend fun savePersona(persona: Persona) = dao.save(persona.toEntity())

    override suspend fun deletePersona(id: String) = dao.delete(id)

    override suspend fun ensureBuiltins() = dao.insertIfMissing(
        BuiltinPersonas.all(clock.now()).map {
            it.toEntity()
        }
    )

    override suspend fun resetBuiltin(id: String) {
        val original = BuiltinPersonas.all(clock.now()).firstOrNull { it.id == id } ?: return
        val createdAt = dao.get(id)?.createdAt ?: original.createdAt
        dao.upsert(original.copy(createdAt = createdAt).toEntity())
    }
}

class UsageRepositoryImpl
@Inject
constructor(private val dao: UsageDao) : UsageRepository {
    override suspend fun record(event: UsageEvent) = dao.insert(event.toEntity())

    override fun observeFirst() = dao.observeFirst()

    override fun observeSums(stretches: List<UsageStretch>): Flow<List<UsageSum>> {
        if (stretches.isEmpty()) return flowOf(emptyList())
        return combine(stretches.map { dao.observeSums(it.from, it.until, it.offsetMillis) }) { parts ->
            parts.flatMap { rows -> rows.map { it.toDomain() } }
        }
    }

    override suspend fun page(from: Long, until: Long, after: UsageEvent?, limit: Int): List<UsageEvent> {
        // Starting where the last page ended lets the index find the place.
        val start = maxOf(from, after?.at ?: from)
        return dao.page(start, until, after?.at ?: Long.MIN_VALUE, after?.id.orEmpty(), limit).map { it.toDomain() }
    }
}
