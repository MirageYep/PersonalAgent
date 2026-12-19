package io.github.mirageyep.personalagent.domain.notify

import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter
import io.github.mirageyep.personalagent.domain.tools.ToolPreview

/** What an approval notification asks, by the kind of preview. */
enum class ApprovalKind { RUN, EDIT_FILE, CREATE_FILE, OPEN_PAGE, NEW_NOTE, CHANGE_NOTE, REMINDER, MEMORY, OTHER }

/**
 * One shortened, redacted line for an approval notification (PLAN §9.3.8). The card in the chat shows exactly what
 * runs; a notification can show only this much, which is why it never offers Allow.
 */
object ApprovalSummary {
    const val MAX_CHARS = 120

    fun kind(preview: ToolPreview): ApprovalKind = when (preview) {
        is ToolPreview.Command -> ApprovalKind.RUN
        is ToolPreview.FileChange -> if (preview.newFile) ApprovalKind.CREATE_FILE else ApprovalKind.EDIT_FILE
        is ToolPreview.Web -> ApprovalKind.OPEN_PAGE
        is ToolPreview.NoteChange -> if (preview.noteId == null) ApprovalKind.NEW_NOTE else ApprovalKind.CHANGE_NOTE
        is ToolPreview.ReminderChange -> ApprovalKind.REMINDER
        is ToolPreview.MemoryChange -> ApprovalKind.MEMORY
        is ToolPreview.Read -> ApprovalKind.OTHER
    }

    fun line(preview: ToolPreview): String {
        val raw =
            when (preview) {
                is ToolPreview.Command -> preview.command.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                is ToolPreview.FileChange -> preview.path
                is ToolPreview.Web -> preview.url
                is ToolPreview.NoteChange -> preview.title
                is ToolPreview.ReminderChange -> preview.text
                is ToolPreview.MemoryChange -> preview.content
                is ToolPreview.Read -> preview.path
            }
        val clean = SensitiveContentFilter.redact(Redactor.redact(raw)).replace(Regex("\\s+"), " ").trim()
        return if (clean.length <= MAX_CHARS) clean else clean.take(MAX_CHARS - 1).trimEnd() + "…"
    }
}
