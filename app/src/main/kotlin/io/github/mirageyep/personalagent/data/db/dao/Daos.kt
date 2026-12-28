package io.github.mirageyep.personalagent.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import io.github.mirageyep.personalagent.data.db.entity.BriefEntity
import io.github.mirageyep.personalagent.data.db.entity.ConversationEntity
import io.github.mirageyep.personalagent.data.db.entity.LifePageEntity
import io.github.mirageyep.personalagent.data.db.entity.LifeSentences
import io.github.mirageyep.personalagent.data.db.entity.MemoryEmbeddingEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEventEntity
import io.github.mirageyep.personalagent.data.db.entity.MessageEntity
import io.github.mirageyep.personalagent.data.db.entity.MessagePartEntity
import io.github.mirageyep.personalagent.data.db.entity.MessageWithParts
import io.github.mirageyep.personalagent.data.db.entity.ModeEntity
import io.github.mirageyep.personalagent.data.db.entity.ModelEntity
import io.github.mirageyep.personalagent.data.db.entity.NoteEntity
import io.github.mirageyep.personalagent.data.db.entity.PersonaEntity
import io.github.mirageyep.personalagent.data.db.entity.ProviderEntity
import io.github.mirageyep.personalagent.data.db.entity.ReminderEntity
import io.github.mirageyep.personalagent.data.db.entity.ScheduledTaskEntity
import io.github.mirageyep.personalagent.data.db.entity.UsageEventEntity
import io.github.mirageyep.personalagent.data.search.FoundRow
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import kotlinx.coroutines.flow.Flow

// All DAOs are suspend/Flow only (no Cursor / SupportSQLite) to keep the later Room 3 move mechanical.
// LIKE patterns must come from likeContains(), which escapes %, _ and \ for ESCAPE '\'.

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY sort_order, created_at")
    fun observeAll(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers WHERE id = :id")
    suspend fun get(id: String): ProviderEntity?

    @Upsert
    suspend fun upsert(provider: ProviderEntity)

    @Query("DELETE FROM providers WHERE id = :id")
    suspend fun delete(id: String)

    @Query(
        """UPDATE providers SET last_test_status = :status, last_test_latency_ms = :latencyMs,
           last_test_at = :at, last_test_message = :message, last_test_models_found = :modelsFound WHERE id = :id"""
    )
    suspend fun updateTest(
        id: String,
        status: ConnectionStatus,
        latencyMs: Long?,
        at: Long,
        message: String,
        modelsFound: Int?
    )

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM providers")
    suspend fun maxSortOrder(): Int
}

@Dao
interface ModelDao {
    @Query("SELECT * FROM models ORDER BY provider_id, sort_order, display_name")
    fun observeAll(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE provider_id = :providerId ORDER BY sort_order, display_name")
    fun observeByProvider(providerId: String): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE id = :id")
    suspend fun get(id: String): ModelEntity?

    @Query("SELECT * FROM models WHERE provider_id = :providerId AND model_id = :modelId")
    suspend fun find(providerId: String, modelId: String): ModelEntity?

    @Upsert
    suspend fun upsertAll(models: List<ModelEntity>)

    @Query("DELETE FROM models WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE models SET favorite = :favorite, updated_at = :at WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, at: Long)
}

/**
 * The personas and models that other rows point to. An open editor or a task that waits may still name one that was
 * deleted meanwhile, and SQLite refuses such a row. So the `save` functions leave it out, as deleting it does in the
 * rows that are stored.
 */
interface TargetDao {
    @Query("SELECT EXISTS(SELECT 1 FROM personas WHERE id = :id)")
    suspend fun hasPersona(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM models WHERE id = :id)")
    suspend fun hasModel(id: String): Boolean
}

@Dao
interface PersonaDao : TargetDao {
    @Query("SELECT * FROM personas ORDER BY sort_order, created_at")
    fun observeAll(): Flow<List<PersonaEntity>>

    @Query("SELECT * FROM personas WHERE id = :id")
    suspend fun get(id: String): PersonaEntity?

    @Upsert
    suspend fun upsert(persona: PersonaEntity)

    @Transaction
    suspend fun save(persona: PersonaEntity) =
        upsert(persona.copy(preferredModelRef = persona.preferredModelRef?.takeIf { hasModel(it) }))

    /** Seeding: existing rows (possibly edited by the user) are kept. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(personas: List<PersonaEntity>)

    @Query("DELETE FROM personas WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ConversationDao : TargetDao {
    @Query(
        """SELECT * FROM conversations WHERE archived = :archived
           ORDER BY pinned DESC, COALESCE(last_message_at, created_at) DESC"""
    )
    fun observeList(archived: Boolean): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observe(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun get(id: String): ConversationEntity?

    @Upsert
    suspend fun upsert(conversation: ConversationEntity)

    @Transaction
    suspend fun save(conversation: ConversationEntity) = upsert(
        conversation.copy(
            personaId = conversation.personaId?.takeIf { hasPersona(it) },
            modelOverrideRef = conversation.modelOverrideRef?.takeIf { hasModel(it) }
        )
    )

    /** With its messages. See [unlinkMessages]. */
    @Transaction
    suspend fun delete(id: String) {
        unlinkMessages(id)
        deleteUnlinked(id)
    }

    /**
     * Every message links to the one before it, and deleting one deletes what follows. SQLite follows such links only
     * 1,000 levels deep and then fails, so before a long chat goes its messages forget each other.
     */
    @Query("UPDATE messages SET parent_id = NULL WHERE conversation_id = :id AND parent_id IS NOT NULL")
    suspend fun unlinkMessages(id: String)

    /** The same for all chats. */
    @Query("UPDATE messages SET parent_id = NULL WHERE parent_id IS NOT NULL")
    suspend fun unlinkAllMessages()

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteUnlinked(id: String)

    /** Follows the visible branches back to :since. Prompts of scheduled tasks are left out. */
    @Query(
        """WITH RECURSIVE path(id, parent_id) AS (
               SELECT m.id, m.parent_id FROM conversations c JOIN messages m ON m.id = c.active_leaf_id
                   LEFT JOIN personas p ON p.id = c.persona_id
               WHERE c.incognito = 0 AND COALESCE(p.uses_memory, 1) = 1 AND m.created_at >= :since
               UNION ALL
               SELECT m.id, m.parent_id FROM path JOIN messages m ON m.id = path.parent_id
               WHERE m.created_at >= :since)
           SELECT c.id AS conversationId, m.id AS messageId, c.title AS conversationTitle, c.archived AS archived,
                  t.text AS text, m.created_at AS at
           FROM path JOIN messages m ON m.id = path.id JOIN conversations c ON c.id = m.conversation_id
                JOIN message_parts t ON t.message_id = m.id AND t.type = 'TEXT'
           WHERE m.role = 'USER' AND m.task_id IS NULL
           ORDER BY m.created_at, m.seq"""
    )
    suspend fun writtenSince(since: Long): List<MessageHitRow>

    /** The longest of one day, whether they are visible or not: see [visibleOf]. Reads only that day. */
    @Query(
        """SELECT c.id AS conversationId, m.id AS messageId, c.title AS conversationTitle, c.archived AS archived,
                  t.text AS text, m.created_at AS at
           FROM messages m CROSS JOIN conversations c ON c.id = m.conversation_id
                LEFT JOIN personas p ON p.id = c.persona_id
                JOIN message_parts t ON t.message_id = m.id AND t.type = 'TEXT'
           WHERE m.created_at >= :from AND m.created_at < :until AND m.role = 'USER' AND m.task_id IS NULL
             AND c.incognito = 0 AND c.tools_enabled = 0 AND COALESCE(p.uses_memory, 1) = 1
           ORDER BY LENGTH(t.text) DESC, m.id LIMIT 20"""
    )
    suspend fun longestBetween(from: Long, until: Long): List<MessageHitRow>

    /** Which of [messageIds], all of the chats [chatIds] and not older than [from], are on the visible branch. */
    @Query(
        """WITH RECURSIVE path(id, parent_id) AS (
               SELECT m.id, m.parent_id FROM conversations c JOIN messages m ON m.id = c.active_leaf_id
               WHERE c.id IN (:chatIds) AND m.created_at >= :from
               UNION ALL
               SELECT m.id, m.parent_id FROM path JOIN messages m ON m.id = path.parent_id
               WHERE m.created_at >= :from)
           SELECT id FROM path WHERE id IN (:messageIds)"""
    )
    suspend fun visibleOf(chatIds: List<String>, messageIds: List<String>, from: Long): List<String>

    @Query("SELECT MIN(created_at) FROM messages")
    suspend fun oldestMessageAt(): Long?

    @Query(
        """SELECT MAX(m.created_at) FROM messages m
           WHERE m.role = 'USER' AND m.created_at <= :until AND m.task_id IS NULL"""
    )
    suspend fun lastWrittenAt(until: Long): Long?

    /** Text of the active leaf; a failed or empty reply falls back to the message before it. */
    @Query(
        """SELECT c.id AS conversationId, COALESCE(
               (SELECT substr(p.text, 1, 300) FROM message_parts p
                WHERE p.message_id = c.active_leaf_id AND p.type = 'TEXT' AND p.text != '' ORDER BY p.idx LIMIT 1),
               (SELECT substr(p.text, 1, 300) FROM message_parts p
                WHERE p.message_id = (SELECT parent_id FROM messages WHERE id = c.active_leaf_id)
                  AND p.type = 'TEXT' ORDER BY p.idx LIMIT 1)) AS text
           FROM conversations c"""
    )
    fun observePreviews(): Flow<List<PreviewRow>>

    @Query(
        """SELECT DISTINCT p.local_path FROM message_parts p JOIN messages m ON m.id = p.message_id
           WHERE p.local_path IS NOT NULL AND (:conversationId IS NULL OR m.conversation_id = :conversationId)"""
    )
    suspend fun attachmentPaths(conversationId: String?): List<String>

    @Query(
        """UPDATE conversations SET memory_cursor_message_id =
               (SELECT m.id FROM messages m WHERE m.conversation_id = conversations.id ORDER BY m.seq DESC LIMIT 1)"""
    )
    suspend fun markAllLearned()

    /** A message of the user, not the task's own prompt, is an answer. */
    @Query(
        """UPDATE conversations SET archived = 1
           WHERE task_id = :taskId AND id != :keep AND archived = 0 AND pinned = 0 AND NOT EXISTS (
               SELECT 1 FROM messages m WHERE m.conversation_id = conversations.id AND m.role = 'USER' AND m.task_id IS NULL)"""
    )
    suspend fun archiveUnanswered(taskId: String, keep: String)
}

data class MessageHitRow(
    val conversationId: String,
    val messageId: String,
    val conversationTitle: String?,
    val archived: Boolean,
    val text: String?,
    val at: Long
)

/** Reads what a search compares. The rules are in `domain/search`. */
@Dao
interface SearchDao {
    @Query("SELECT * FROM conversations WHERE title != '' ORDER BY COALESCE(last_message_at, created_at) DESC")
    suspend fun titled(): List<ConversationEntity>

    /** Newest first. */
    @Query(
        """SELECT m.id FROM messages m WHERE m.task_id IS NULL AND EXISTS (
               SELECT 1 FROM message_parts p
               WHERE p.message_id = m.id AND p.type = 'TEXT' AND p.text LIKE :pattern ESCAPE '\')
           ORDER BY m.created_at DESC, m.seq DESC"""
    )
    suspend fun messagesWith(pattern: String): List<String>

    /** [messagesWith] for a few messages, also with their places among the hits. */
    @Query(
        """SELECT m.id AS message_id, m.created_at AS at, m.seq FROM messages m
           WHERE m.id IN (:ids) AND m.task_id IS NULL AND EXISTS (
               SELECT 1 FROM message_parts p
               WHERE p.message_id = m.id AND p.type = 'TEXT' AND p.text LIKE :pattern ESCAPE '\')"""
    )
    suspend fun messagesWithin(ids: List<String>, pattern: String): List<FoundRow>

    /** What belongs into the index, newest first. */
    @Query(
        """SELECT m.id, m.created_at AS at, m.seq, COALESCE(SUM(LENGTH(p.text)), 0) AS size
           FROM messages m LEFT JOIN message_parts p ON p.message_id = m.id AND p.type = 'TEXT'
           WHERE m.task_id IS NULL AND m.status NOT IN ('PENDING', 'STREAMING')
           GROUP BY m.id ORDER BY m.created_at DESC, m.seq DESC"""
    )
    suspend fun finished(): List<SearchEntryRow>

    @Query(
        """SELECT m.id, m.created_at AS at, m.seq, COALESCE(SUM(LENGTH(p.text)), 0) AS size
           FROM messages m LEFT JOIN message_parts p ON p.message_id = m.id AND p.type = 'TEXT'
           WHERE m.id IN (:ids) AND m.task_id IS NULL AND m.status NOT IN ('PENDING', 'STREAMING')
           GROUP BY m.id"""
    )
    suspend fun finishedOf(ids: List<String>): List<SearchEntryRow>

    @Query("SELECT id FROM messages WHERE task_id IS NULL AND status IN ('PENDING', 'STREAMING')")
    suspend fun unfinished(): List<String>

    /** One row for each part, because parts between two texts decide how the texts are joined. */
    @Query(
        """SELECT m.conversation_id AS conversationId, m.id AS messageId, c.title AS conversationTitle,
                  c.archived AS archived, m.created_at AS at, p.idx AS idx, p.type AS type,
                  CASE WHEN p.type = 'TEXT' THEN p.text END AS text
           FROM messages m JOIN conversations c ON c.id = m.conversation_id JOIN message_parts p ON p.message_id = m.id
           WHERE m.id IN (:ids)"""
    )
    suspend fun texts(ids: List<String>): List<SearchTextRow>
}

data class SearchEntryRow(val id: String, val at: Long, val seq: Int, val size: Int)

data class SearchTextRow(
    val conversationId: String,
    val messageId: String,
    val conversationTitle: String?,
    val archived: Boolean,
    val at: Long,
    val idx: Int,
    val type: PartType,
    val text: String?
)

data class PreviewRow(val conversationId: String, val text: String?)

@Dao
interface MessageDao {
    @Transaction
    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY seq")
    fun observeForConversation(conversationId: String): Flow<List<MessageWithParts>>

    @Transaction
    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun get(id: String): MessageWithParts?

    @Upsert
    suspend fun upsertMessage(message: MessageEntity)

    @Query("DELETE FROM message_parts WHERE message_id = :messageId")
    suspend fun deleteParts(messageId: String)

    @Insert
    suspend fun insertParts(parts: List<MessagePartEntity>)

    /** Replaces a message and its parts atomically. */
    @Transaction
    suspend fun save(message: MessageEntity, parts: List<MessagePartEntity>) {
        upsertMessage(message)
        deleteParts(message.id)
        if (parts.isNotEmpty()) insertParts(parts)
    }

    /** A message and all that follow it, in every branch. In parts, see [ConversationDao.unlinkMessages]. */
    @Transaction
    suspend fun delete(id: String) {
        val parts = withFollowing(id).chunked(500)
        parts.forEach { unlink(it) }
        parts.forEach { deleteUnlinked(it) }
    }

    @Query(
        """WITH RECURSIVE sub(id) AS (
               SELECT id FROM messages WHERE id = :id
               UNION ALL
               SELECT m.id FROM sub JOIN messages m ON m.parent_id = sub.id)
           SELECT id FROM sub"""
    )
    suspend fun withFollowing(id: String): List<String>

    @Query("UPDATE messages SET parent_id = NULL WHERE id IN (:ids)")
    suspend fun unlink(ids: List<String>)

    @Query("DELETE FROM messages WHERE id IN (:ids)")
    suspend fun deleteUnlinked(ids: List<String>)

    @Query("SELECT COALESCE(MAX(seq), -1) + 1 FROM messages WHERE conversation_id = :conversationId")
    suspend fun nextSeq(conversationId: String): Int

    @Query("UPDATE messages SET status = :to WHERE status IN (:from) AND created_at < :createdBefore")
    suspend fun updateStatuses(from: List<MessageStatus>, to: MessageStatus, createdBefore: Long): Int
}

@Dao
interface MemoryDao {
    @Query("SELECT EXISTS(SELECT 1 FROM memories WHERE id = :id)")
    suspend fun has(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM conversations WHERE id = :id)")
    suspend fun hasConversation(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE id = :id)")
    suspend fun hasMessage(id: String): Boolean

    /** Puts null for a link to a row that is gone: a plain upsert would break the foreign key and close the app. */
    @Transaction
    suspend fun save(memory: MemoryEntity) = upsert(
        memory.copy(
            sourceConversationId = memory.sourceConversationId?.takeIf { hasConversation(it) },
            sourceMessageId = memory.sourceMessageId?.takeIf { hasMessage(it) },
            supersededById = memory.supersededById?.takeIf { has(it) }
        )
    )

    @Query("SELECT * FROM memories WHERE status IN (:statuses) ORDER BY pinned DESC, updated_at DESC")
    fun observeByStatus(statuses: List<MemoryStatus>): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun get(id: String): MemoryEntity?

    @Upsert
    suspend fun upsert(memory: MemoryEntity)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteRow(id: String)

    /** Also deletes what the Life map says from it. */
    @Transaction
    suspend fun delete(id: String) {
        deleteRow(id)
        for (page in lifePages()) {
            LifeSentences.without(id, page.sentences)?.let { updateLifePage(page.copy(sentences = it)) }
        }
    }

    @Query("SELECT * FROM life_pages")
    suspend fun lifePages(): List<LifePageEntity>

    @Update
    suspend fun updateLifePage(page: LifePageEntity)

    @Query("DELETE FROM memories")
    suspend fun deleteRows()

    @Query("DELETE FROM life_pages")
    suspend fun deleteLifePages()

    @Transaction
    suspend fun deleteAll() {
        deleteRows()
        deleteLifePages()
    }

    @Insert
    suspend fun insertEvent(event: MemoryEventEntity)

    @Query("SELECT * FROM memory_events WHERE conversation_id = :conversationId ORDER BY at, rowid")
    fun observeEvents(conversationId: String): Flow<List<MemoryEventEntity>>

    @Query("UPDATE memories SET use_count = use_count + 1, last_used_at = :at WHERE id IN (:ids)")
    suspend fun markUsed(ids: List<String>, at: Long)

    @Query("SELECT * FROM memory_events WHERE memory_id = :memoryId ORDER BY at, rowid")
    suspend fun events(memoryId: String): List<MemoryEventEntity>

    /** Everything one run of tidying up changed, oldest first. */
    @Query("SELECT * FROM memory_events WHERE run_id = :runId ORDER BY at, rowid")
    suspend fun eventsOfRun(runId: String): List<MemoryEventEntity>

    @Query(
        """SELECT * FROM memory_events WHERE run_id = (SELECT run_id FROM memory_events WHERE run_id IS NOT NULL
        GROUP BY run_id ORDER BY MIN(at) DESC, MIN(rowid) DESC LIMIT 1) ORDER BY at, rowid"""
    )
    fun observeLastRun(): Flow<List<MemoryEventEntity>>

    @Query(
        """SELECT e.memory_id FROM memory_events e WHERE e.action = 'RESTORED' AND e.run_id IS NOT NULL AND NOT EXISTS
        (SELECT 1 FROM memory_events n WHERE n.memory_id = e.memory_id
        AND (n.at > e.at OR (n.at = e.at AND n.rowid > e.rowid)))"""
    )
    suspend fun takenBack(): List<String>

    @Query("SELECT * FROM memory_embeddings WHERE space = :space")
    suspend fun embeddings(space: String): List<MemoryEmbeddingEntity>

    @Query("SELECT memory_id, content_hash FROM memory_embeddings WHERE space = :space")
    fun observeHashes(space: String): Flow<List<EmbeddingHashRow>>

    @Upsert
    suspend fun upsertEmbedding(embedding: MemoryEmbeddingEntity)

    /** Leaves out memories that were deleted meanwhile. */
    @Transaction
    suspend fun saveEmbeddings(embeddings: List<MemoryEmbeddingEntity>) =
        embeddings.forEach { if (has(it.memoryId)) upsertEmbedding(it) }

    @Query("DELETE FROM memory_embeddings")
    suspend fun clearEmbeddings()
}

data class EmbeddingHashRow(
    @ColumnInfo(name = "memory_id") val memoryId: String,
    @ColumnInfo(name = "content_hash") val contentHash: Int
)

@Dao
interface LifeMapDao {
    @Query("SELECT * FROM life_pages")
    fun observe(): Flow<List<LifePageEntity>>

    /** The new map takes the place of the old one as a whole. */
    @Transaction
    suspend fun replace(pages: List<LifePageEntity>) {
        clear()
        insert(pages)
    }

    @Insert
    suspend fun insert(pages: List<LifePageEntity>)

    @Query("DELETE FROM life_pages")
    suspend fun clear()
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(event: UsageEventEntity)

    @Query("SELECT MIN(at) FROM usage_events")
    fun observeFirst(): Flow<Long?>

    @Query(USAGE_SUMS)
    fun observeSums(from: Long, until: Long, offset: Long): Flow<List<UsageSumRow>>

    @Query(
        """SELECT * FROM usage_events
        WHERE at >= :from AND at < :until AND (at > :afterAt OR (at = :afterAt AND id > :afterId))
        ORDER BY at, id LIMIT :limit"""
    )
    suspend fun page(from: Long, until: Long, afterAt: Long, afterId: String, limit: Int): List<UsageEventEntity>
}

/**
 * The calls from :from until before :until by local day (:offset is the zone's, in milliseconds). Grouped by all that
 * decides their price, so that adding up the tokens first gives the same cost (PLAN §9.4.22).
 */
internal const val USAGE_SUMS =
    """SELECT (e.at + :offset) / 86400000 AS day, e.purpose, e.provider_id, e.model_id_snapshot,
        e.cost_usd IS NOT NULL AS recorded, COALESCE(e.in_tokens > m.price_long_above, 0) AS long_prompt,
        COUNT(*) AS calls, SUM(e.in_tokens IS NULL AND e.out_tokens IS NULL) AS silent, TOTAL(e.cost_usd) AS cost,
        COALESCE(SUM(e.in_tokens), 0) AS input, COALESCE(SUM(e.out_tokens), 0) AS output,
        COALESCE(SUM(e.cache_read_tokens), 0) AS cache_read, COALESCE(SUM(e.cache_write_tokens), 0) AS cache_write,
        COALESCE(SUM(e.cache_write_1h_tokens), 0) AS cache_write_1h,
        COALESCE(SUM(e.reasoning_tokens), 0) AS reasoning, COALESCE(SUM(e.web_search_requests), 0) AS searches
        FROM usage_events e LEFT JOIN models m ON m.provider_id = e.provider_id AND m.model_id = e.model_id_snapshot
        WHERE e.at >= :from AND e.at < :until
        GROUP BY day, e.purpose, e.provider_id, e.model_id_snapshot, recorded, long_prompt"""

/** One row of [USAGE_SUMS]; [day] counts from 1970-01-01. */
data class UsageSumRow(
    val day: Long,
    val purpose: UsagePurpose,
    @ColumnInfo(name = "provider_id") val providerId: String?,
    @ColumnInfo(name = "model_id_snapshot") val modelId: String?,
    val recorded: Boolean,
    @ColumnInfo(name = "long_prompt") val longPrompt: Boolean,
    val calls: Int,
    val silent: Int,
    val cost: Double,
    val input: Long,
    val output: Long,
    @ColumnInfo(name = "cache_read") val cacheRead: Long,
    @ColumnInfo(name = "cache_write") val cacheWrite: Long,
    @ColumnInfo(name = "cache_write_1h") val cacheWrite1h: Long,
    val reasoning: Long,
    val searches: Long
)

@Dao
interface ModeDao : TargetDao {
    @Query("SELECT * FROM modes ORDER BY sort_order, created_at")
    fun observeAll(): Flow<List<ModeEntity>>

    @Query("SELECT * FROM modes WHERE id = :id")
    suspend fun get(id: String): ModeEntity?

    @Upsert
    suspend fun upsertAll(modes: List<ModeEntity>)

    /** What was deleted since a mode was read becomes the default, as in the stored ones. */
    @Transaction
    suspend fun save(modes: List<ModeEntity>) = upsertAll(
        modes.map { mode ->
            mode.copy(
                personaId = mode.personaId?.takeIf { hasPersona(it) },
                modelRef = mode.modelRef?.takeIf { hasModel(it) }
            )
        }
    )

    @Query("DELETE FROM modes WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updated_at DESC, rowid DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY updated_at DESC, rowid DESC")
    suspend fun all(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: String): NoteEntity?

    @Upsert
    suspend fun upsert(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: String)

    /** Deletes a note and returns it, for Undo. */
    @Transaction
    suspend fun take(id: String): NoteEntity? = get(id)?.also { delete(id) }

    @Query("SELECT * FROM notes WHERE created_at >= :from AND created_at < :until ORDER BY created_at")
    suspend fun createdBetween(from: Long, until: Long): List<NoteEntity>

    @Query("SELECT * FROM notes ORDER BY updated_at DESC, rowid DESC LIMIT :limit")
    suspend fun newest(limit: Int): List<NoteEntity>
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE status IN (:statuses) ORDER BY due_at, rowid")
    fun observeByStatus(statuses: List<ReminderStatus>): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE source_conversation_id = :conversationId ORDER BY due_at, rowid")
    fun observeForConversation(conversationId: String): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: String): ReminderEntity?

    @Upsert
    suspend fun upsert(reminder: ReminderEntity)

    @Query("SELECT * FROM reminders WHERE status = :status ORDER BY due_at, rowid")
    suspend fun withStatus(status: ReminderStatus): List<ReminderEntity>

    @Query("SELECT COUNT(*) FROM reminders WHERE status = :status")
    suspend fun count(status: ReminderStatus): Int
}

@Dao
interface TaskDao : TargetDao {
    @Query("SELECT * FROM scheduled_tasks ORDER BY created_at, rowid")
    fun observeAll(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun get(id: String): ScheduledTaskEntity?

    @Upsert
    suspend fun upsert(task: ScheduledTaskEntity)

    /** What was deleted since [task] was read becomes the default, as in the stored ones. */
    @Transaction
    suspend fun save(task: ScheduledTaskEntity) = upsert(
        task.copy(
            personaId = task.personaId?.takeIf { hasPersona(it) },
            modelRef = task.modelRef?.takeIf { hasModel(it) }
        )
    )

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun delete(id: String)
}

/** Whole tables, for backups. Inserting skips rows that exist, so restoring can never overwrite anything. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM providers ORDER BY sort_order, created_at")
    suspend fun providers(): List<ProviderEntity>

    @Query("SELECT * FROM models ORDER BY provider_id, sort_order")
    suspend fun models(): List<ModelEntity>

    @Query("SELECT * FROM personas ORDER BY sort_order, created_at")
    suspend fun personas(): List<PersonaEntity>

    @Query("SELECT * FROM conversations ORDER BY created_at")
    suspend fun conversations(): List<ConversationEntity>

    @Transaction
    @Query("SELECT * FROM messages ORDER BY conversation_id, seq")
    suspend fun messages(): List<MessageWithParts>

    @Query("SELECT * FROM memories ORDER BY created_at")
    suspend fun memories(): List<MemoryEntity>

    @Query("SELECT * FROM notes ORDER BY created_at")
    suspend fun notes(): List<NoteEntity>

    @Query("SELECT * FROM reminders ORDER BY created_at")
    suspend fun reminders(): List<ReminderEntity>

    /** The newest calls, at most [limit], oldest first. */
    @Query("SELECT * FROM (SELECT * FROM usage_events ORDER BY at DESC, id DESC LIMIT :limit) ORDER BY at, id")
    suspend fun usage(limit: Int): List<UsageEventEntity>

    @Query("SELECT * FROM modes ORDER BY sort_order, created_at")
    suspend fun modes(): List<ModeEntity>

    @Query("SELECT * FROM scheduled_tasks ORDER BY created_at, rowid")
    suspend fun tasks(): List<ScheduledTaskEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addProviders(rows: List<ProviderEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addModels(rows: List<ModelEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addPersonas(rows: List<PersonaEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addConversations(rows: List<ConversationEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMessages(rows: List<MessageEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addParts(rows: List<MessagePartEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMemories(rows: List<MemoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addNotes(rows: List<NoteEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addReminders(rows: List<ReminderEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addUsage(rows: List<UsageEventEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addModes(rows: List<ModeEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTasks(rows: List<ScheduledTaskEntity>)

    @Upsert
    suspend fun replacePersonas(rows: List<PersonaEntity>)

    @Upsert
    suspend fun replaceMemories(rows: List<MemoryEntity>)
}

/** Builds a `%…%` LIKE pattern that matches [query] literally (use with `ESCAPE '\'`). */
fun likeContains(query: String): String =
    "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

@Dao
interface BriefDao {
    @Query("SELECT * FROM briefs ORDER BY day DESC LIMIT 1")
    fun observe(): Flow<BriefEntity?>

    /** Replaces the one of an earlier day. */
    @Transaction
    suspend fun save(brief: BriefEntity) {
        clear()
        insert(brief)
    }

    @Insert
    suspend fun insert(brief: BriefEntity)

    @Query("DELETE FROM briefs")
    suspend fun clear()
}
