package io.github.mirageyep.personalagent.domain.threads

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.tools.Workspace
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the user can do with a whole thread, from any screen. */
@Singleton
class ThreadActions
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val coordinator: GenerationCoordinator,
    private val attachments: AttachmentStore,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    private val pending = MutableStateFlow<Map<String, Job>>(emptyMap())

    /** Threads without the ones waiting to be deleted. */
    fun observe(archived: Boolean = false): Flow<List<Conversation>> =
        combine(conversations.observeConversations(archived), pending) { list, gone -> list.filter { it.id !in gone } }

    /** One thread; null when it is gone or waits to be deleted. */
    fun observeChat(id: String): Flow<Conversation?> =
        combine(conversations.observeConversation(id), pending) { chat, gone -> chat?.takeIf { it.id !in gone } }

    fun isPending(id: String) = id in pending.value

    suspend fun rename(id: String, title: String) {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE)
        if (clean.isEmpty()) return
        conversations.updateConversation(id) { it.copy(title = clean, titleSource = TitleSource.USER) }
    }

    suspend fun setPinned(id: String, pinned: Boolean) {
        conversations.updateConversation(id) { it.copy(pinned = pinned) }
    }

    suspend fun setArchived(id: String, archived: Boolean) {
        conversations.updateConversation(id) { it.copy(archived = archived) }
    }

    /** Takes effect with the next message. */
    suspend fun setPersona(id: String, personaId: String) =
        conversations.updateConversation(id) { it.copy(personaId = personaId) }

    /** Persona, model and effort in one write, from the next message on. Null leaves one to the defaults. */
    suspend fun setTarget(id: String, personaId: String?, modelRef: String?, effort: ReasoningEffort?) =
        conversations.updateConversation(id) {
            it.copy(personaId = personaId, modelOverrideRef = modelRef, effortOverride = effort)
        }

    /** Coding tools are offered in this thread from its next message on. */
    suspend fun setTools(id: String, on: Boolean) = conversations.updateConversation(id) { it.copy(toolsEnabled = on) }

    /** The project folder inside the workspace; blank is the workspace itself. Invalid names are ignored. */
    suspend fun setWorkspaceDir(id: String, dir: String) {
        val clean = dir.trim().trim('/')
        if (clean.isNotEmpty() && !Workspace.isValidProject(clean)) return
        conversations.updateConversation(id) { it.copy(workspaceDir = clean.ifEmpty { null }) }
    }

    /** Tools allowed without asking here ask again. */
    suspend fun clearToolGrants(id: String) = conversations.updateConversation(id) { it.copy(toolGrants = emptyList()) }

    /** An incognito thread neither uses nor adds memories. What was said in it stays unlearned when it is turned off. */
    suspend fun setIncognito(id: String, incognito: Boolean) {
        val newest = conversations.observeMessages(id).first().maxByOrNull { it.seq }?.id
        conversations.updateConversation(id) {
            it.copy(
                incognito = incognito,
                memoryCursorMessageId = if (incognito) it.memoryCursorMessageId else newest
            )
        }
    }

    /**
     * Hides the thread at once and deletes it after [undoMs], unless [undoDelete] is called. [undoMs] has to outlast
     * the offer to undo. If the app dies first, the thread comes back rather than being lost.
     */
    fun delete(id: String, undoMs: Long = UNDO_MS) {
        pending.update { old ->
            if (id in old) return
            old + (id to scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { deleteAfter(id, undoMs) })
        }
        pending.value[id]?.start()
    }

    fun undoDelete(id: String) {
        pending.value[id]?.cancel()
        pending.update { it - id }
    }

    private suspend fun deleteAfter(id: String, undoMs: Long) {
        delay(undoMs)
        coordinator.stop(id)
        val files = conversations.attachmentPaths(id)
        conversations.deleteConversation(id)
        attachments.delete(files)
        pending.update { it - id }
    }

    /** The visible branch as a Markdown document; null when the thread is gone. */
    suspend fun exportMarkdown(id: String, zone: ZoneId = ZoneId.systemDefault()): String? {
        val conversation = conversations.getConversation(id) ?: return null
        val path = ThreadPath.compute(conversations.observeMessages(id).first(), conversation.activeLeafId)
        return ThreadMarkdown.render(conversation, path, zone)
    }

    companion object {
        const val UNDO_MS = 12_000L
        const val MAX_TITLE = 80
    }
}

object ThreadMarkdown {
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

    fun render(conversation: Conversation, path: List<Message>, zone: ZoneId): String = buildString {
        appendLine("# ${conversation.title ?: "Cupcake"}")
        for (m in path) {
            val images = m.parts.count { it.type == PartType.IMAGE }
            val files = m.parts.filter { it.type == PartType.FILE }.map { it.fileName ?: "file" }
            if (m.text().isBlank() && images == 0 && files.isEmpty()) continue
            val who = if (m.role == MessageRole.USER) "You" else m.modelIdSnapshot ?: "Assistant"
            appendLine()
            appendLine("## $who · ${time.format(Instant.ofEpochMilli(m.createdAt).atZone(zone))}")
            appendLine()
            repeat(images) { appendLine("_[image]_") }
            files.forEach { appendLine("_[file: $it]_") }
            if (m.text().isNotBlank()) appendLine(m.text())
        }
    }

    /** A safe file name without an extension. */
    fun fileName(title: String?): String =
        title.orEmpty().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}\\s]+"), " ").trim().trim('.').take(60).ifBlank {
            "Cupcake"
        }
}
