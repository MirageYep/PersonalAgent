package io.github.mirageyep.personalagent.domain.backup

import io.github.mirageyep.personalagent.domain.memory.MemoryText
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import java.time.Instant
import java.time.ZoneId

/** What the database holds. */
data class StoredData(
    val providers: List<Provider> = emptyList(),
    val models: List<ModelConfig> = emptyList(),
    val personas: List<Persona> = emptyList(),
    val threads: List<Conversation> = emptyList(),
    val messages: List<Message> = emptyList(),
    val memories: List<Memory> = emptyList(),
    val notes: List<Note> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    /** Only the newest [Backup.MAX_USAGE] calls, oldest first. */
    val usage: List<UsageEvent> = emptyList(),
    val modes: List<ChatMode> = emptyList(),
    val tasks: List<ScheduledTask> = emptyList()
)

/** Rows to add, in an order that satisfies every reference. */
data class RestorePlan(
    val add: StoredData,
    /** Built-in personas the user never changed here, with the version from the backup. */
    val replacePersonas: List<Persona>,
    /** The backup's settings, pointing at models and personas that will exist. */
    val settings: AppSettings,
    /** The device's own journal without a single message, which gives way to the one of the file. */
    val emptyJournalId: String? = null
) {
    val images: Set<String>
        get() = add.messages.flatMap { m -> m.parts.mapNotNull { it.localPath } }.toSet()
}

/**
 * Restoring adds what is missing and never changes or deletes what is on the device. A file may be old, edited or
 * damaged, so every reference is checked: unknown ones are cleared, and messages without their parent are left out.
 */
object BackupMerge {
    /**
     * [now] decides which reminders in the file were missed, [zone] when the next date of a repeating one is.
     * [journalId] is the chat that is the journal on this device.
     */
    fun plan(
        backup: Backup,
        device: StoredData,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        journalId: String? = null
    ): RestorePlan {
        val providers = backup.providers.distinctBy { it.id }.newTo(device.providers.ids { it.id }) { it.id }
        val providerIds = device.providers.ids { it.id } + providers.map { it.id }

        // Model reference in the backup → reference on the device.
        val refs = HashMap<String, String>()
        val bySlot = device.models.associateTo(HashMap()) { (it.providerId to it.modelId) to it.id }
        val deviceModels = device.models.ids { it.id }
        val models =
            backup.models.filter { m ->
                val slot = m.providerId to m.modelId
                when {
                    m.id in refs -> false

                    m.id in deviceModels -> {
                        refs[m.id] = m.id
                        false
                    }

                    m.providerId !in providerIds -> false

                    slot in bySlot -> {
                        refs[m.id] = bySlot.getValue(slot)
                        false
                    }

                    else -> {
                        refs[m.id] = m.id
                        bySlot[slot] = m.id
                        true
                    }
                }
            }

        val builtins = BuiltinPersonas.all(0).associateBy { it.id }
        val cleanPersonas =
            backup.personas.distinctBy { it.id }.map {
                val builtin = builtins[it.id]
                it.copy(
                    preferredModelRef = refs[it.preferredModelRef],
                    isBuiltin = builtin != null,
                    isDefault = builtin?.isDefault == true
                )
            }
        val devicePersonas = device.personas.associateBy { it.id }
        val personas = cleanPersonas.filter { it.id !in devicePersonas }
        val replaced =
            cleanPersonas.filter { p ->
                val here = devicePersonas[p.id]
                here != null && here.isUntouchedBuiltin(builtins) && !p.isUntouchedBuiltin(builtins)
            }
        val personaIds = devicePersonas.keys + personas.map { it.id }

        val messagesByThread = backup.messages.groupBy { it.conversationId }
        val threads = ArrayList<Conversation>()
        val messages = ArrayList<Message>()
        val messageIds = device.messages.ids { it.id }.toMutableSet()
        for (t in backup.threads.distinctBy { it.id }.newTo(device.threads.ids { it.id }) { it.id }) {
            val kept = LinkedHashMap<String, Message>()
            for (m in messagesByThread[t.id].orEmpty().sortedBy { it.seq }) {
                if (m.id in messageIds || (m.parentId != null && m.parentId !in kept)) continue
                messageIds += m.id
                // Before 1.12.0 only the place in the chat said that a task had sent a message.
                val task = t.taskId.takeIf { m.seq == 0 && m.role == MessageRole.USER }
                kept[m.id] = clean(m, providerIds, refs).copy(taskId = m.taskId ?: task)
            }
            val newest = kept.keys.lastOrNull()
            val summed = t.summaryThroughId?.takeIf { it in kept }
            threads +=
                t.copy(
                    personaId = t.personaId?.takeIf { it in personaIds },
                    modelOverrideRef = refs[t.modelOverrideRef],
                    activeLeafId = t.activeLeafId?.takeIf { it in kept } ?: newest,
                    // Permission to skip approvals is given on this device only.
                    toolGrants = emptyList(),
                    // A cursor that is gone must not make old messages look unread.
                    memoryCursorMessageId = t.memoryCursorMessageId?.let { if (it in kept) it else newest },
                    summary = t.summary.takeIf { summed != null },
                    summaryThroughId = summed
                )
            messages += kept.values
        }

        val threadIds = device.threads.ids { it.id } + threads.map { it.id }
        val deviceMemories = device.memories.ids { it.id }
        val known = device.memories.mapTo(HashSet()) { MemoryText.key(it.content) }
        val newMemories =
            backup.memories.distinctBy { it.id }.newTo(deviceMemories) { it.id }
                .map { it.copy(content = MemoryText.clean(it.content)) }
                .filter {
                    val key = MemoryText.key(it.content)
                    key.isNotEmpty() && !SensitiveContentFilter.isSensitive(it.content) && known.add(key)
                }
        val memoryIds = deviceMemories + newMemories.map { it.id }
        val memories =
            newMemories.map { m ->
                m.copy(
                    sourceConversationId = m.sourceConversationId?.takeIf { it in threadIds },
                    sourceMessageId = m.sourceMessageId?.takeIf { it in messageIds },
                    supersededById = m.supersededById?.takeIf { it in memoryIds && it != m.id }
                )
            }

        val notes =
            backup.notes.distinctBy { it.id }.newTo(device.notes.ids { it.id }) { it.id }.map { n ->
                n.copy(
                    sourceConversationId = n.sourceConversationId?.takeIf { it in threadIds },
                    sourceMessageId = n.sourceMessageId?.takeIf { it in messageIds }
                )
            }
        val reminders =
            backup.reminders.distinctBy { it.id }.newTo(device.reminders.ids { it.id }) { it.id }.map { r ->
                // One that came due while it was only in the file was missed, unless it comes again.
                val missed = r.status == ReminderStatus.PENDING && r.dueAt <= now
                val next = if (missed) r.recurrence?.next(Instant.ofEpochMilli(now), zone) else null
                r.copy(
                    dueAt = next?.toEpochMilli() ?: r.dueAt,
                    zoneId = if (next != null) zone.id else r.zoneId,
                    status = if (missed && next == null) ReminderStatus.MISSED else r.status,
                    sourceConversationId = r.sourceConversationId?.takeIf { it in threadIds },
                    sourceMessageId = r.sourceMessageId?.takeIf { it in messageIds }
                )
            }

        // Providers and models may be gone: their calls still count. Calls older than the device's list are found when
        // they are added.
        val usage =
            backup.usage.distinctBy { it.id }.newTo(device.usage.ids { it.id }) { it.id }
                .filter { it.isPlausible() }
                .map { it.copy(conversationId = null) }

        val modes =
            backup.modes.distinctBy { it.id }.newTo(device.modes.ids { it.id }) { it.id }
                .filter { it.name.isNotBlank() }
                .map { m ->
                    m.copy(personaId = m.personaId?.takeIf { it in personaIds }, modelRef = refs[m.modelRef])
                }

        val tasks =
            backup.tasks.distinctBy { it.id }.newTo(device.tasks.ids { it.id }) { it.id }
                .filter { it.name.isNotBlank() && it.prompt.isNotBlank() && it.recurrence != null }
                .map { t ->
                    t.copy(
                        name = t.name.take(ScheduledTask.MAX_NAME_CHARS),
                        prompt = t.prompt.take(ScheduledTask.MAX_PROMPT_CHARS),
                        personaId = t.personaId?.takeIf { it in personaIds },
                        modelRef = refs[t.modelRef],
                        // Nothing starts to cost money by itself because a file was opened.
                        enabled = false
                    )
                }

        val s = backup.settings
        val ownJournal = journalId?.takeIf { id -> device.threads.any { it.id == id } }
        val writtenIn = ownJournal != null && device.messages.any { it.conversationId == ownJournal }
        val theirJournal = s.journalId?.takeIf { it in threadIds }
        val journal = if (writtenIn) ownJournal else theirJournal ?: ownJournal
        return RestorePlan(
            add =
                StoredData(
                    providers.map { it.toProvider() },
                    models,
                    personas,
                    threads,
                    messages,
                    memories,
                    notes,
                    reminders,
                    usage,
                    modes,
                    tasks
                ),
            replacePersonas = replaced,
            settings =
                s.copy(
                    activeModelRef = refs[s.activeModelRef],
                    utilityModelRef = refs[s.utilityModelRef],
                    defaultPersonaId = s.defaultPersonaId?.takeIf { it in personaIds },
                    recentModelRefs = s.recentModelRefs.mapNotNull { refs[it] }.distinct(),
                    toolPolicies = importedPolicies(s.toolPolicies),
                    // Reaching this phone's network is allowed on this device only.
                    webFetchLocalNetwork = false,
                    // So is what Cupcake does by itself.
                    checkIn = false,
                    dayText = false,
                    memoryTidy = false,
                    lifeMapAuto = false,
                    journalId = journal,
                    onboardingDone = true
                ),
            emptyJournalId = ownJournal?.takeIf { it != journal }
        )
    }

    private fun clean(m: Message, providers: Set<String>, refs: Map<String, String>) = m.copy(
        status =
            when (m.status) {
                MessageStatus.PENDING, MessageStatus.STREAMING -> MessageStatus.INTERRUPTED
                else -> m.status
            },
        providerId = m.providerId?.takeIf { it in providers },
        modelRef = refs[m.modelRef],
        parts =
            m.parts.distinctBy { it.idx }.map { part ->
                // Only plain file names: a path must never lead out of the image folder.
                part.copy(messageId = m.id, localPath = part.localPath?.substringAfterLast('/'))
            }
    )

    /** A negative number would lower the total. */
    private fun UsageEvent.isPlausible(): Boolean {
        val counts =
            with(usage) {
                listOf(
                    inputTokens,
                    outputTokens,
                    cacheReadTokens,
                    cacheWriteTokens,
                    cacheWrite1hTokens,
                    reasoningTokens,
                    webSearchRequests
                )
            }
        return at >= 0 && (costUsd ?: 0.0) >= 0 && counts.all { (it ?: 0) >= 0 }
    }

    /** A file can turn tools off or make them ask, but never make a tool more permissive than its default. */
    private fun importedPolicies(policies: Map<String, ToolPolicy>): Map<String, ToolPolicy> =
        policies.filterKeys { it in ToolCatalog.all }.mapValues { (name, policy) ->
            if (policy == ToolPolicy.AUTO &&
                ToolCatalog.defaultPolicy(name) == ToolPolicy.ASK
            ) {
                ToolPolicy.ASK
            } else {
                policy
            }
        }

    private fun Persona.isUntouchedBuiltin(builtins: Map<String, Persona>): Boolean {
        val original = builtins[id] ?: return false
        return original == copy(createdAt = original.createdAt, updatedAt = original.updatedAt)
    }

    private fun <T> List<T>.ids(id: (T) -> String): Set<String> = mapTo(HashSet(), id)

    private fun <T> List<T>.newTo(existing: Set<String>, id: (T) -> String): List<T> = filter { id(it) !in existing }
}
