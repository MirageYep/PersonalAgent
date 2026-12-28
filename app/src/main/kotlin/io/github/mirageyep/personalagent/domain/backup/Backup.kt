package io.github.mirageyep.personalagent.domain.backup

import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.provider.ExportedProvider
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Everything the user made, in one file (PLAN §4.10). API keys and secret header values are never included.
 *
 * The domain classes are stored as they are, so renaming a field changes the format: `BackupCodecTest` compares with a
 * stored file, and an incompatible change needs a new [VERSION] that still reads the old one.
 */
@Serializable
data class Backup(
    val type: String = TYPE,
    val version: Int = VERSION,
    val exportedAt: String,
    val appVersion: String,
    val providers: List<BackupProvider> = emptyList(),
    val models: List<ModelConfig> = emptyList(),
    val personas: List<Persona> = emptyList(),
    val threads: List<Conversation> = emptyList(),
    val messages: List<Message> = emptyList(),
    val memories: List<Memory> = emptyList(),
    val profile: UserProfile = UserProfile(),
    val settings: AppSettings = AppSettings(),
    val notes: List<Note> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    /** The newest [MAX_USAGE] calls, without the ids of their chats. */
    @Serializable(with = BackupUsage::class) val usage: List<UsageEvent> = emptyList(),
    val modes: List<ChatMode> = emptyList(),
    val tasks: List<ScheduledTask> = emptyList()
) {
    companion object {
        const val TYPE = "personalagent.backup"
        const val VERSION = 1

        /** At about 300 bytes a call, far less than a backup may hold. */
        const val MAX_USAGE = 50_000
    }
}

@Serializable
data class BackupProvider(
    val id: String,
    val config: ExportedProvider,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toProvider() = Provider(
        id = id,
        name = config.name,
        presetId = config.presetId,
        apiFormat = config.apiFormat,
        baseUrl = config.baseUrl,
        authScheme = config.auth.scheme,
        authHeaderName = config.auth.headerName,
        headers = config.headers.map { if (it.secret) it.copy(value = null) else it },
        options = config.options,
        extraBody = config.extraBody,
        enabled = enabled,
        sortOrder = sortOrder,
        hasApiKey = false,
        lastTest = null,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun of(p: Provider) = BackupProvider(
            p.id,
            TransferCodec.exported(p, emptyList()),
            p.enabled,
            p.sortOrder,
            p.createdAt,
            p.updatedAt
        )
    }
}

enum class BackupError { NOT_A_BACKUP, NEWER_VERSION, DAMAGED, TOO_LARGE, UNREADABLE }

sealed interface BackupResult {
    data class Ok(val backup: Backup) : BackupResult

    data class Failed(val error: BackupError) : BackupResult
}

object BackupCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }

    fun encode(backup: Backup): String = json.encodeToString(Backup.serializer(), backup)

    fun decode(text: String): BackupResult {
        val root =
            try {
                json.parseToJsonElement(text) as? JsonObject
            } catch (e: SerializationException) {
                null
            } ?: return BackupResult.Failed(BackupError.NOT_A_BACKUP)
        if ((root["type"] as? JsonPrimitive)?.content != Backup.TYPE) {
            return BackupResult.Failed(BackupError.NOT_A_BACKUP)
        }
        val version = (root["version"] as? JsonPrimitive)?.content?.toIntOrNull()
        if (version == null || version < 1) return BackupResult.Failed(BackupError.DAMAGED)
        if (version > Backup.VERSION) return BackupResult.Failed(BackupError.NEWER_VERSION)
        return try {
            BackupResult.Ok(json.decodeFromJsonElement(Backup.serializer(), root))
        } catch (e: IllegalArgumentException) { // includes SerializationException
            BackupResult.Failed(BackupError.DAMAGED)
        }
    }
}
