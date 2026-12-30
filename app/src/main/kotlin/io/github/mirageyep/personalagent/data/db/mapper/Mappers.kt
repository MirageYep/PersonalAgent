package io.github.mirageyep.personalagent.data.db.mapper

import io.github.mirageyep.personalagent.data.db.dao.UsageSumRow
import io.github.mirageyep.personalagent.data.db.entity.ConversationEntity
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
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import java.time.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Lenient JSON for values stored in the database (unknown keys from newer versions are ignored). */
val DbJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

private val headerListSerializer = ListSerializer(HeaderSpec.serializer())

// ---- Provider ----

/** Secret header values are always dropped before storage. */
fun Provider.toEntity(): ProviderEntity = ProviderEntity(
    id = id,
    name = name,
    presetId = presetId,
    apiFormat = apiFormat,
    baseUrl = baseUrl,
    authScheme = authScheme,
    authHeaderName = authHeaderName,
    headersJson = DbJson.encodeToString(
        headerListSerializer,
        headers.map {
            if (it.secret) it.copy(value = null) else it
        }
    ),
    optionsJson = DbJson.encodeToString(ProviderOptions.serializer(), options),
    extraBodyJson = extraBody?.let { DbJson.encodeToString(JsonObject.serializer(), it) },
    enabled = enabled,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    lastTestStatus = lastTest?.status,
    lastTestLatencyMs = lastTest?.latencyMs,
    lastTestAt = lastTest?.at,
    lastTestMessage = lastTest?.message,
    lastTestModelsFound = lastTest?.modelsFound
)

fun ProviderEntity.toDomain(hasApiKey: Boolean): Provider = Provider(
    id = id,
    name = name,
    presetId = presetId,
    apiFormat = apiFormat,
    baseUrl = baseUrl,
    authScheme = authScheme,
    authHeaderName = authHeaderName,
    headers = runCatching { DbJson.decodeFromString(headerListSerializer, headersJson) }.getOrDefault(emptyList()),
    options = runCatching {
        DbJson.decodeFromString(ProviderOptions.serializer(), optionsJson)
    }.getOrDefault(ProviderOptions()),
    extraBody = extraBodyJson?.let {
        runCatching { DbJson.decodeFromString(JsonObject.serializer(), it) }.getOrNull()
    },
    enabled = enabled,
    sortOrder = sortOrder,
    hasApiKey = hasApiKey,
    lastTest =
        if (lastTestStatus != null && lastTestAt != null) {
            ConnectionTestResult(
                lastTestStatus,
                lastTestLatencyMs,
                lastTestModelsFound,
                null,
                null,
                lastTestMessage.orEmpty(),
                lastTestAt
            )
        } else {
            null
        },
    createdAt = createdAt,
    updatedAt = updatedAt
)

// ---- Model ----

fun ModelConfig.toEntity(): ModelEntity = ModelEntity(
    id = id,
    providerId = providerId,
    modelId = modelId,
    displayName = displayName,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    capVision = capabilities.vision,
    capPdf = capabilities.pdf,
    capTools = capabilities.tools,
    capReasoning = capabilities.reasoning,
    reasoningEfforts = capabilities.reasoningEfforts.joinToString(",") { it.stored },
    capDisableReasoning = capabilities.canDisableReasoning,
    capTemperature = capabilities.temperature,
    capStructured = capabilities.structuredOutput,
    priceIn = pricing?.inputPerMTok,
    priceOut = pricing?.outputPerMTok,
    priceCacheRead = pricing?.cacheReadPerMTok,
    priceCacheWrite = pricing?.cacheWritePerMTok,
    defMaxTokens = defaults.maxOutputTokens,
    defTemperature = defaults.temperature,
    defEffort = defaults.reasoningEffort,
    defShowThinking = defaults.showThinking,
    favorite = favorite,
    enabled = enabled,
    source = source,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    priceLongAbove = pricing?.longPrompt?.aboveTokens,
    priceLongIn = pricing?.longPrompt?.inputFactor,
    priceLongOut = pricing?.longPrompt?.outputFactor,
    priceUpdatedAt = pricingUpdatedAt
)

fun ModelEntity.toDomain(): ModelConfig = ModelConfig(
    id = id,
    providerId = providerId,
    modelId = modelId,
    displayName = displayName,
    capabilities =
        ModelCapabilities(
            vision = capVision,
            pdf = capPdf,
            tools = capTools,
            reasoning = capReasoning,
            reasoningEfforts = csvToEfforts(reasoningEfforts),
            canDisableReasoning = capDisableReasoning,
            temperature = capTemperature,
            structuredOutput = capStructured
        ),
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    pricing =
        if (listOf(priceIn, priceOut, priceCacheRead, priceCacheWrite).all { it == null }) {
            null
        } else {
            ModelPricing(priceIn, priceOut, priceCacheRead, priceCacheWrite, longPromptPrice())
        },
    defaults = GenerationDefaults(defMaxTokens, defTemperature, defEffort, defShowThinking),
    favorite = favorite,
    enabled = enabled,
    source = source,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    pricingUpdatedAt = priceUpdatedAt
)

private fun ModelEntity.longPromptPrice(): LongPromptPrice? {
    return LongPromptPrice(priceLongAbove ?: return null, priceLongIn ?: return null, priceLongOut ?: return null)
}

private fun csvToEfforts(csv: String): List<ReasoningEffort> =
    csv.split(',').mapNotNull(ReasoningEffort::ofStored).distinct()

// ---- Persona ----

fun Persona.toEntity() = PersonaEntity(
    id, name, glyph, accentArgb, systemPrompt, preferredModelRef, defaultEffort, usesMemory, greeting,
    isBuiltin, isDefault, sortOrder, createdAt, updatedAt, toolsEnabled
)

fun PersonaEntity.toDomain() = Persona(
    id, name, glyph, accentArgb, systemPrompt, preferredModelRef, defaultEffort, usesMemory, greeting,
    isBuiltin, isDefault, sortOrder, createdAt, updatedAt, toolsEnabled
)

// ---- Mode ----

fun ChatMode.toEntity() = ModeEntity(id, name, personaId, modelRef, effort, sortOrder, createdAt, updatedAt)

fun ModeEntity.toDomain() = ChatMode(id, name, personaId, modelRef, effort, sortOrder, createdAt, updatedAt)

// ---- Conversation ----

fun Conversation.toEntity() = ConversationEntity(
    id, title, titleSource, personaId, modelOverrideRef, effortOverride, activeLeafId, pinned, archived, incognito,
    memoryCursorMessageId, createdAt, updatedAt, lastMessageAt, totalInTokens, totalOutTokens, totalCostUsd,
    summary, summaryThroughId, toolsEnabled, workspaceDir, toolGrants.takeIf { it.isNotEmpty() }?.joinToString(","),
    taskId
)

fun ConversationEntity.toDomain() = Conversation(
    id, title, titleSource, personaId, modelOverrideRef, effortOverride, activeLeafId, pinned, archived, incognito,
    memoryCursorMessageId, createdAt, updatedAt, lastMessageAt, totalInTokens, totalOutTokens, totalCostUsd,
    toolsEnabled, workspaceDir, toolGrants?.split(",")?.filter { it.isNotBlank() }.orEmpty(), taskId,
    summary, summaryThroughId
)

// ---- Message ----

fun Message.toEntity() = MessageEntity(
    id = id,
    conversationId = conversationId,
    parentId = parentId,
    seq = seq,
    role = role,
    status = status,
    providerId = providerId,
    modelRef = modelRef,
    modelIdSnapshot = modelIdSnapshot,
    providerNameSnapshot = providerNameSnapshot,
    personaIdSnapshot = personaIdSnapshot,
    createdAt = createdAt,
    completedAt = completedAt,
    ttftMs = ttftMs,
    durationMs = durationMs,
    inTokens = usage?.inputTokens,
    outTokens = usage?.outputTokens,
    cacheReadTokens = usage?.cacheReadTokens,
    cacheWriteTokens = usage?.cacheWriteTokens,
    reasoningTokens = usage?.reasoningTokens,
    reportedCostUsd = usage?.reportedCostUsd,
    costUsd = costUsd,
    stopReason = stopReason,
    errorCode = errorCode,
    errorMessage = errorMessage,
    memoryIdsUsed = memoryIdsUsed.joinToString(","),
    webSearchRequests = usage?.webSearchRequests,
    cacheWrite1hTokens = usage?.cacheWrite1hTokens,
    taskId = taskId
)

fun MessagePart.toEntity() = MessagePartEntity(
    id, messageId, idx, type, text, mimeType, localPath, width, height, toolCallId, toolName, toolArgsJson,
    toolResultJson, isError, signature, replayFormat, replayModelId, replayJson, toolStatus, fileName, citationsJson
)

fun MessagePartEntity.toDomain() = MessagePart(
    id, messageId, idx, type, text, mimeType, localPath, width, height, toolCallId, toolName, toolArgsJson,
    toolResultJson, isError, signature, replayFormat, replayModelId, replayJson, toolStatus, fileName, citationsJson
)

fun MessageWithParts.toDomain(): Message {
    val m = message
    val hasUsage = listOf(
        m.inTokens,
        m.outTokens,
        m.cacheReadTokens,
        m.cacheWriteTokens,
        m.reasoningTokens,
        m.reportedCostUsd,
        m.webSearchRequests,
        m.cacheWrite1hTokens
    ).any {
        it !=
            null
    }
    return Message(
        id = m.id,
        conversationId = m.conversationId,
        parentId = m.parentId,
        seq = m.seq,
        role = m.role,
        status = m.status,
        providerId = m.providerId,
        modelRef = m.modelRef,
        modelIdSnapshot = m.modelIdSnapshot,
        providerNameSnapshot = m.providerNameSnapshot,
        personaIdSnapshot = m.personaIdSnapshot,
        createdAt = m.createdAt,
        completedAt = m.completedAt,
        ttftMs = m.ttftMs,
        durationMs = m.durationMs,
        usage =
            if (hasUsage) {
                TokenUsage(
                    m.inTokens,
                    m.outTokens,
                    m.cacheReadTokens,
                    m.cacheWriteTokens,
                    m.reasoningTokens,
                    m.reportedCostUsd,
                    m.webSearchRequests,
                    m.cacheWrite1hTokens
                )
            } else {
                null
            },
        costUsd = m.costUsd,
        stopReason = m.stopReason,
        errorCode = m.errorCode,
        errorMessage = m.errorMessage,
        memoryIdsUsed = m.memoryIdsUsed.split(',').filter { it.isNotBlank() },
        parts = parts.sortedBy { it.idx }.map { it.toDomain() },
        taskId = m.taskId
    )
}

// ---- Memory ----

fun Memory.toEntity() = MemoryEntity(
    id, content, type, importance.coerceIn(1, 5), status, pinned, sensitive, source, sourceConversationId,
    sourceMessageId, supersededById, createdAt, updatedAt, lastUsedAt, useCount
)

fun MemoryEntity.toDomain() = Memory(
    id, content, type, importance, status, pinned, sensitive, source, sourceConversationId, sourceMessageId,
    supersededById, createdAt, updatedAt, lastUsedAt, useCount
)

fun MemoryEvent.toEntity() = MemoryEventEntity(id, memoryId, action, oldContent, newContent, conversationId, at, runId)

fun MemoryEventEntity.toDomain() = MemoryEvent(id, memoryId, action, oldContent, newContent, conversationId, at, runId)

// ---- Usage ----

fun UsageEvent.toEntity() = UsageEventEntity(
    id, at, purpose, providerId, modelIdSnapshot, conversationId, usage.inputTokens, usage.outputTokens,
    usage.cacheReadTokens, usage.cacheWriteTokens, usage.reasoningTokens, costUsd, usage.webSearchRequests,
    usage.cacheWrite1hTokens
)

fun UsageEventEntity.toDomain() = UsageEvent(
    id = id,
    at = at,
    purpose = purpose,
    providerId = providerId,
    modelIdSnapshot = modelIdSnapshot,
    conversationId = conversationId,
    usage =
        TokenUsage(
            inputTokens = inTokens,
            outputTokens = outTokens,
            cacheReadTokens = cacheReadTokens,
            cacheWriteTokens = cacheWriteTokens,
            reasoningTokens = reasoningTokens,
            webSearchRequests = webSearchRequests,
            cacheWrite1hTokens = cacheWrite1hTokens
        ),
    costUsd = costUsd
)

fun UsageSumRow.toDomain() = UsageSum(
    day = LocalDate.ofEpochDay(day),
    purpose = purpose,
    providerId = providerId,
    modelId = modelId,
    recorded = recorded,
    longPrompt = longPrompt,
    calls = calls,
    silent = silent,
    costUsd = cost,
    tokens = TokenSums(input, output, cacheRead, cacheWrite, cacheWrite1h, reasoning, searches)
)

// ---- Notes and reminders ----

fun Note.toEntity() = NoteEntity(id, title, body, sourceConversationId, sourceMessageId, createdAt, updatedAt)

fun NoteEntity.toDomain() = Note(id, title, body, sourceConversationId, sourceMessageId, createdAt, updatedAt)

fun Reminder.toEntity() = ReminderEntity(
    id, text, dueAt, zoneId, status, sourceConversationId, sourceMessageId, createdAt, updatedAt, firedAt, repeat
)

fun ReminderEntity.toDomain() = Reminder(
    id, text, dueAt, zoneId, status, sourceConversationId, sourceMessageId, createdAt, updatedAt, firedAt, repeat
)

fun ScheduledTask.toEntity() = ScheduledTaskEntity(
    id, name, prompt, schedule, personaId, modelRef, effort, withWeek, enabled, createdAt, updatedAt, run.since,
    run.attempt, run.retryAt, run.lastDay?.toString(), run.failures, run.lastAt, run.lastResult, run.lastChatId,
    run.lastCostUsd, inJournal, run.lastMessageId
)

fun ScheduledTaskEntity.toDomain() = ScheduledTask(
    id, name, prompt, schedule, personaId, modelRef, effort, withWeek, enabled, createdAt, updatedAt,
    inJournal,
    TaskRun(
        since, attempt, retryAt, lastDay?.let(LocalDate::parse), failures, lastAt, lastResult, lastChatId, lastCostUsd,
        lastMessageId
    )
)
