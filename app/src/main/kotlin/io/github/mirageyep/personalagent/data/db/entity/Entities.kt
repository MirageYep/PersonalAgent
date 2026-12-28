package io.github.mirageyep.personalagent.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.model.UsagePurpose

/*
 * Room schema v1 (PLAN §5). Ids are TEXT UUIDs, times epoch millis, enums TEXT names.
 * After any real install, every change here needs a migration plus a MigrationTestHelper test.
 */

@Entity(tableName = "providers", indices = [Index("sort_order")])
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "preset_id") val presetId: String?,
    @ColumnInfo(name = "api_format") val apiFormat: ApiFormat,
    @ColumnInfo(name = "base_url") val baseUrl: String,
    @ColumnInfo(name = "auth_scheme") val authScheme: AuthScheme,
    @ColumnInfo(name = "auth_header_name") val authHeaderName: String?,
    /** JSON list of HeaderSpec; secret values are null here and live in the SecretStore. */
    @ColumnInfo(name = "headers_json") val headersJson: String,
    @ColumnInfo(name = "options_json") val optionsJson: String,
    @ColumnInfo(name = "extra_body_json") val extraBodyJson: String?,
    val enabled: Boolean,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_test_status") val lastTestStatus: ConnectionStatus?,
    @ColumnInfo(name = "last_test_latency_ms") val lastTestLatencyMs: Long?,
    @ColumnInfo(name = "last_test_at") val lastTestAt: Long?,
    @ColumnInfo(name = "last_test_message") val lastTestMessage: String?,
    @ColumnInfo(name = "last_test_models_found") val lastTestModelsFound: Int?
)

@Entity(
    tableName = "models",
    foreignKeys = [ForeignKey(ProviderEntity::class, ["id"], ["provider_id"], onDelete = CASCADE)],
    indices = [Index(value = ["provider_id", "model_id"], unique = true)]
)
data class ModelEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "provider_id") val providerId: String,
    @ColumnInfo(name = "model_id") val modelId: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "context_window") val contextWindow: Int?,
    @ColumnInfo(name = "max_output_tokens") val maxOutputTokens: Int?,
    @ColumnInfo(name = "cap_vision") val capVision: Boolean,
    @ColumnInfo(name = "cap_pdf") val capPdf: Boolean,
    @ColumnInfo(name = "cap_tools") val capTools: Boolean,
    @ColumnInfo(name = "cap_reasoning") val capReasoning: Boolean,
    /** CSV of thinking levels, as sent to the API (older rows: enum names). */
    @ColumnInfo(name = "reasoning_efforts") val reasoningEfforts: String,
    @ColumnInfo(name = "cap_disable_reasoning") val capDisableReasoning: Boolean,
    @ColumnInfo(name = "cap_temperature") val capTemperature: Boolean,
    @ColumnInfo(name = "cap_structured") val capStructured: Boolean,
    @ColumnInfo(name = "price_in") val priceIn: Double?,
    @ColumnInfo(name = "price_out") val priceOut: Double?,
    @ColumnInfo(name = "price_cache_read") val priceCacheRead: Double?,
    @ColumnInfo(name = "price_cache_write") val priceCacheWrite: Double?,
    @ColumnInfo(name = "def_max_tokens") val defMaxTokens: Int?,
    @ColumnInfo(name = "def_temperature") val defTemperature: Double?,
    @ColumnInfo(name = "def_effort") val defEffort: ReasoningEffort?,
    @ColumnInfo(name = "def_show_thinking") val defShowThinking: Boolean,
    val favorite: Boolean,
    val enabled: Boolean,
    val source: ModelSource,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** Above this many input tokens a request costs [priceLongIn] and [priceLongOut] times as much. */
    @ColumnInfo(name = "price_long_above") val priceLongAbove: Int? = null,
    @ColumnInfo(name = "price_long_in") val priceLongIn: Double? = null,
    @ColumnInfo(name = "price_long_out") val priceLongOut: Double? = null,
    /** When the prices were saved from models.dev. */
    @ColumnInfo(name = "price_updated_at") val priceUpdatedAt: Long? = null
)

@Entity(
    tableName = "personas",
    foreignKeys = [ForeignKey(ModelEntity::class, ["id"], ["preferred_model_ref"], onDelete = SET_NULL)],
    indices = [Index("preferred_model_ref")]
)
data class PersonaEntity(
    @PrimaryKey val id: String,
    val name: String,
    val glyph: String,
    @ColumnInfo(name = "accent_argb") val accentArgb: Long?,
    @ColumnInfo(name = "system_prompt") val systemPrompt: String,
    @ColumnInfo(name = "preferred_model_ref") val preferredModelRef: String?,
    @ColumnInfo(name = "default_effort") val defaultEffort: ReasoningEffort?,
    @ColumnInfo(name = "uses_memory") val usesMemory: Boolean,
    val greeting: String?,
    @ColumnInfo(name = "is_builtin") val isBuiltin: Boolean,
    @ColumnInfo(name = "is_default") val isDefault: Boolean,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "tools_enabled", defaultValue = "0") val toolsEnabled: Boolean = false
)

@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(PersonaEntity::class, ["id"], ["persona_id"], onDelete = SET_NULL),
        ForeignKey(ModelEntity::class, ["id"], ["model_override_ref"], onDelete = SET_NULL)
    ],
    indices = [Index("persona_id"), Index("model_override_ref"), Index("archived", "pinned", "last_message_at")]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String?,
    @ColumnInfo(name = "title_source") val titleSource: TitleSource,
    @ColumnInfo(name = "persona_id") val personaId: String?,
    @ColumnInfo(name = "model_override_ref") val modelOverrideRef: String?,
    @ColumnInfo(name = "effort_override") val effortOverride: ReasoningEffort?,
    @ColumnInfo(name = "active_leaf_id") val activeLeafId: String?,
    val pinned: Boolean,
    val archived: Boolean,
    val incognito: Boolean,
    @ColumnInfo(name = "memory_cursor_message_id") val memoryCursorMessageId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_message_at") val lastMessageAt: Long?,
    @ColumnInfo(name = "total_in_tokens") val totalInTokens: Long,
    @ColumnInfo(name = "total_out_tokens") val totalOutTokens: Long,
    @ColumnInfo(name = "total_cost_usd") val totalCostUsd: Double,
    val summary: String?,
    @ColumnInfo(name = "summary_through_id") val summaryThroughId: String?,
    @ColumnInfo(name = "tools_enabled", defaultValue = "0") val toolsEnabled: Boolean = false,
    @ColumnInfo(name = "workspace_dir") val workspaceDir: String? = null,
    /** Comma-separated tool names; null is none. */
    @ColumnInfo(name = "tool_grants") val toolGrants: String? = null,
    /** The scheduled task that started it (schema 11). No foreign key: a deleted task leaves its chats. */
    @ColumnInfo(name = "task_id") val taskId: String? = null
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(ConversationEntity::class, ["id"], ["conversation_id"], onDelete = CASCADE),
        ForeignKey(MessageEntity::class, ["id"], ["parent_id"], onDelete = CASCADE),
        ForeignKey(ProviderEntity::class, ["id"], ["provider_id"], onDelete = SET_NULL),
        ForeignKey(ModelEntity::class, ["id"], ["model_ref"], onDelete = SET_NULL)
    ],
    indices = [
        Index(
            "conversation_id",
            "seq"
        ), Index("parent_id"), Index("provider_id"), Index("model_ref"), Index("status"), Index("created_at")
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val seq: Int,
    val role: MessageRole,
    val status: MessageStatus,
    @ColumnInfo(name = "provider_id") val providerId: String?,
    @ColumnInfo(name = "model_ref") val modelRef: String?,
    @ColumnInfo(name = "model_id_snapshot") val modelIdSnapshot: String?,
    @ColumnInfo(name = "provider_name_snapshot") val providerNameSnapshot: String?,
    @ColumnInfo(name = "persona_id_snapshot") val personaIdSnapshot: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
    @ColumnInfo(name = "ttft_ms") val ttftMs: Long?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "in_tokens") val inTokens: Int?,
    @ColumnInfo(name = "out_tokens") val outTokens: Int?,
    @ColumnInfo(name = "cache_read_tokens") val cacheReadTokens: Int?,
    @ColumnInfo(name = "cache_write_tokens") val cacheWriteTokens: Int?,
    @ColumnInfo(name = "reasoning_tokens") val reasoningTokens: Int?,
    @ColumnInfo(name = "reported_cost_usd") val reportedCostUsd: Double?,
    @ColumnInfo(name = "cost_usd") val costUsd: Double?,
    @ColumnInfo(name = "stop_reason") val stopReason: StopReason?,
    @ColumnInfo(name = "error_code") val errorCode: String?,
    @ColumnInfo(name = "error_message") val errorMessage: String?,
    /** CSV of memory ids injected for this reply. */
    @ColumnInfo(name = "memory_ids_used") val memoryIdsUsed: String,
    @ColumnInfo(name = "web_search_requests") val webSearchRequests: Int? = null,
    @ColumnInfo(name = "cache_write_1h_tokens") val cacheWrite1hTokens: Int? = null,
    /** The scheduled task that sent it (schema 12). No foreign key, as in the conversation. */
    @ColumnInfo(name = "task_id") val taskId: String? = null
)

@Entity(
    tableName = "message_parts",
    foreignKeys = [ForeignKey(MessageEntity::class, ["id"], ["message_id"], onDelete = CASCADE)],
    indices = [Index(value = ["message_id", "idx"], unique = true)]
)
data class MessagePartEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    val idx: Int,
    val type: PartType,
    val text: String?,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    @ColumnInfo(name = "local_path") val localPath: String?,
    val width: Int?,
    val height: Int?,
    @ColumnInfo(name = "tool_call_id") val toolCallId: String?,
    @ColumnInfo(name = "tool_name") val toolName: String?,
    @ColumnInfo(name = "tool_args_json") val toolArgsJson: String?,
    @ColumnInfo(name = "tool_result_json") val toolResultJson: String?,
    @ColumnInfo(name = "is_error") val isError: Boolean,
    val signature: String?,
    @ColumnInfo(name = "replay_format") val replayFormat: ApiFormat?,
    @ColumnInfo(name = "replay_model_id") val replayModelId: String?,
    @ColumnInfo(name = "replay_json") val replayJson: String?,
    @ColumnInfo(name = "tool_status") val toolStatus: ToolRunStatus? = null,
    @ColumnInfo(name = "file_name") val fileName: String? = null,
    @ColumnInfo(name = "citations_json") val citationsJson: String? = null
)

data class MessageWithParts(
    @Embedded val message: MessageEntity,
    @Relation(parentColumn = "id", entityColumn = "message_id")
    val parts: List<MessagePartEntity>
)

@Entity(
    tableName = "memories",
    foreignKeys = [
        ForeignKey(ConversationEntity::class, ["id"], ["source_conversation_id"], onDelete = SET_NULL),
        ForeignKey(MessageEntity::class, ["id"], ["source_message_id"], onDelete = SET_NULL),
        ForeignKey(MemoryEntity::class, ["id"], ["superseded_by_id"], onDelete = SET_NULL)
    ],
    indices = [
        Index("status", "type"),
        Index("updated_at"),
        Index("source_conversation_id"),
        Index("source_message_id"),
        Index("superseded_by_id")
    ]
)
data class MemoryEntity(
    @PrimaryKey val id: String,
    val content: String,
    val type: MemoryType,
    val importance: Int,
    val status: MemoryStatus,
    val pinned: Boolean,
    val sensitive: Boolean,
    val source: MemorySource,
    @ColumnInfo(name = "source_conversation_id") val sourceConversationId: String?,
    @ColumnInfo(name = "source_message_id") val sourceMessageId: String?,
    @ColumnInfo(name = "superseded_by_id") val supersededById: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Long?,
    @ColumnInfo(name = "use_count") val useCount: Int
)

@Entity(
    tableName = "memory_events",
    foreignKeys = [ForeignKey(MemoryEntity::class, ["id"], ["memory_id"], onDelete = CASCADE)],
    indices = [Index("memory_id"), Index("run_id")]
)
data class MemoryEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "memory_id") val memoryId: String,
    val action: MemoryAction,
    @ColumnInfo(name = "old_content") val oldContent: String?,
    @ColumnInfo(name = "new_content") val newContent: String?,
    @ColumnInfo(name = "conversation_id") val conversationId: String?,
    val at: Long,
    @ColumnInfo(name = "run_id") val runId: String? = null
)

/** What a memory means, as numbers (PLAN §9.5.4). It counts only for [space] and the text with [contentHash]. */
@Entity(
    tableName = "memory_embeddings",
    foreignKeys = [ForeignKey(MemoryEntity::class, ["id"], ["memory_id"], onDelete = CASCADE)]
)
class MemoryEmbeddingEntity(
    @PrimaryKey @ColumnInfo(name = "memory_id") val memoryId: String,
    val space: String,
    @ColumnInfo(name = "content_hash") val contentHash: Int,
    /** Float32, little-endian. */
    val vector: ByteArray
)

/** One topic of the Life map (PLAN §9.5.4). No backup has it. */
@Entity(tableName = "life_pages")
data class LifePageEntity(
    @PrimaryKey val topic: String,
    /** JSON: the sentences, each with the ids of its memories. */
    val sentences: String,
    val model: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/** Kept even when the provider or thread is deleted, so spend history stays accurate. */
@Entity(tableName = "usage_events", indices = [Index("at")])
data class UsageEventEntity(
    @PrimaryKey val id: String,
    val at: Long,
    val purpose: UsagePurpose,
    @ColumnInfo(name = "provider_id") val providerId: String?,
    @ColumnInfo(name = "model_id_snapshot") val modelIdSnapshot: String?,
    @ColumnInfo(name = "conversation_id") val conversationId: String?,
    @ColumnInfo(name = "in_tokens") val inTokens: Int?,
    @ColumnInfo(name = "out_tokens") val outTokens: Int?,
    @ColumnInfo(name = "cache_read_tokens") val cacheReadTokens: Int?,
    @ColumnInfo(name = "cache_write_tokens") val cacheWriteTokens: Int?,
    @ColumnInfo(name = "reasoning_tokens") val reasoningTokens: Int?,
    @ColumnInfo(name = "cost_usd") val costUsd: Double?,
    @ColumnInfo(name = "web_search_requests") val webSearchRequests: Int? = null,
    @ColumnInfo(name = "cache_write_1h_tokens") val cacheWrite1hTokens: Int? = null
)

/** Notes (schema 5, PLAN §9.3.5). Deleting the chat that saved a note keeps the note. */
@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(ConversationEntity::class, ["id"], ["source_conversation_id"], onDelete = SET_NULL),
        ForeignKey(MessageEntity::class, ["id"], ["source_message_id"], onDelete = SET_NULL)
    ],
    indices = [Index("updated_at"), Index("source_conversation_id"), Index("source_message_id")]
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    @ColumnInfo(name = "source_conversation_id") val sourceConversationId: String?,
    @ColumnInfo(name = "source_message_id") val sourceMessageId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/** Modes (schema 10, PLAN §9.4.23). Deleting the persona or the model leaves the default in its place. */
@Entity(
    tableName = "modes",
    foreignKeys = [
        ForeignKey(PersonaEntity::class, ["id"], ["persona_id"], onDelete = SET_NULL),
        ForeignKey(ModelEntity::class, ["id"], ["model_ref"], onDelete = SET_NULL)
    ],
    indices = [Index("persona_id"), Index("model_ref")]
)
data class ModeEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "persona_id") val personaId: String?,
    @ColumnInfo(name = "model_ref") val modelRef: String?,
    val effort: ReasoningEffort?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/** Reminders (schema 5, PLAN §9.3.6). Deleting the chat that set one keeps it. */
@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(ConversationEntity::class, ["id"], ["source_conversation_id"], onDelete = SET_NULL),
        ForeignKey(MessageEntity::class, ["id"], ["source_message_id"], onDelete = SET_NULL)
    ],
    indices = [Index("status", "due_at"), Index("source_conversation_id"), Index("source_message_id")]
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val text: String,
    @ColumnInfo(name = "due_at") val dueAt: Long,
    @ColumnInfo(name = "zone_id") val zoneId: String,
    val status: ReminderStatus,
    @ColumnInfo(name = "source_conversation_id") val sourceConversationId: String?,
    @ColumnInfo(name = "source_message_id") val sourceMessageId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "fired_at") val firedAt: Long?,
    /** When it comes back (schema 11); null is once. */
    val repeat: String? = null
)

/** Scheduled tasks (schema 11, PLAN §9.5.2); from [since] on, where each one stands. */
@Entity(
    tableName = "scheduled_tasks",
    foreignKeys = [
        ForeignKey(PersonaEntity::class, ["id"], ["persona_id"], onDelete = SET_NULL),
        ForeignKey(ModelEntity::class, ["id"], ["model_ref"], onDelete = SET_NULL)
    ],
    indices = [Index("persona_id"), Index("model_ref")]
)
data class ScheduledTaskEntity(
    @PrimaryKey val id: String,
    val name: String,
    val prompt: String,
    val schedule: String,
    @ColumnInfo(name = "persona_id") val personaId: String?,
    @ColumnInfo(name = "model_ref") val modelRef: String?,
    val effort: ReasoningEffort?,
    @ColumnInfo(name = "with_week") val withWeek: Boolean,
    val enabled: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val since: Long,
    val attempt: Int,
    @ColumnInfo(name = "retry_at") val retryAt: Long?,
    /** An ISO date. */
    @ColumnInfo(name = "last_day") val lastDay: String?,
    val failures: Int,
    @ColumnInfo(name = "last_at") val lastAt: Long?,
    @ColumnInfo(name = "last_result") val lastResult: TaskResult?,
    @ColumnInfo(name = "last_chat_id") val lastChatId: String?,
    @ColumnInfo(name = "last_cost_usd") val lastCostUsd: Double?,
    @ColumnInfo(name = "in_journal", defaultValue = "0") val inJournal: Boolean = false,
    @ColumnInfo(name = "last_message_id") val lastMessageId: String? = null
)

/** The sentences about a day on Home (PLAN §9.5.3). Only the newest is kept, and no backup has it. */
@Entity(tableName = "briefs")
data class BriefEntity(
    /** An ISO date. */
    @PrimaryKey val day: String,
    val text: String,
    /** The lines it was written from. */
    @ColumnInfo(name = "made_from") val madeFrom: String,
    val model: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)
