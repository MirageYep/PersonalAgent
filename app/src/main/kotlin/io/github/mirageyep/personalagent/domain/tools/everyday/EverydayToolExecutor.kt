package io.github.mirageyep.personalagent.domain.tools.everyday

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.BadArgs
import io.github.mirageyep.personalagent.domain.tools.CommandRisk
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolArgs
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolDetails
import io.github.mirageyep.personalagent.domain.tools.ToolJob
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.ToolScope
import java.time.DateTimeException
import java.time.ZoneId

/** The everyday tools (PLAN §9.3.3): no Termux, only Cupcake's own data, the clock and the web. */
class EverydayToolExecutor(
    private val notes: NoteRepository,
    private val memory: MemoryManager,
    private val clock: Clock,
    private val ids: IdGenerator
) {
    /** The tools that exist so far, in catalog order. */
    private val implemented =
        setOf(EverydayTools.GET_TIME, EverydayTools.SEARCH_NOTES, EverydayTools.SAVE_NOTE, EverydayTools.REMEMBER)

    fun specs(settings: AppSettings, scope: ToolScope): List<ToolSpec> = EverydaySchemas.all.filter { spec ->
        spec.name in implemented && ToolCatalog.policy(settings, spec.name) != ToolPolicy.OFF && when (spec.name) {
            EverydayTools.SEARCH_NOTES, EverydayTools.SAVE_NOTE -> scope.notes
            EverydayTools.REMEMBER -> scope.memory
            else -> true
        }
    }

    suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared {
        if (call.name !in implemented) return invalid(call, "there is no tool named \"${call.name}\".")
        return try {
            val args = ToolArgs.parse(call.argumentsJson)
            when (call.name) {
                EverydayTools.GET_TIME -> getTime(call, args, context)
                EverydayTools.SEARCH_NOTES -> searchNotes(call, args, context)
                EverydayTools.SAVE_NOTE -> saveNote(call, args, context)
                else -> remember(call, args, context)
            }
        } catch (e: BadArgs) {
            invalid(call, e.message.orEmpty())
        }
    }

    // ---- get_time ----

    private fun getTime(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val name = args.string("timezone")?.trim()?.takeIf { it.isNotEmpty() }
        val zone =
            if (name == null) {
                context.zone
            } else {
                try {
                    ZoneId.of(name)
                } catch (e: DateTimeException) {
                    throw BadArgs(EverydayResults.badZone(name))
                }
            }
        return ready(call, ToolPreview.Read(call.name, zone.id)) {
            ToolOutcome(ToolRunStatus.OK, TimeText.now(clock.now(), zone))
        }
    }

    // ---- search_notes ----

    private suspend fun searchNotes(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val id = args.string("note_id")?.trim()?.takeIf { it.isNotEmpty() }
        val query = args.string("query")?.trim().orEmpty()
        if (id != null) {
            val note = notes.get(id) ?: throw BadArgs(EverydayResults.noNote(id))
            return ready(call, ToolPreview.Read(call.name, note.title)) {
                val text = EverydayResults.fullNote(notes.get(id) ?: note, context.zone)
                ToolOutcome(ToolRunStatus.OK, text, ToolDetails(outcome = FOUND, count = 1, itemId = id))
            }
        }
        return ready(call, ToolPreview.Read(call.name, query)) {
            val (text, count) = search(query, context.zone)
            ToolOutcome(ToolRunStatus.OK, text, ToolDetails(outcome = FOUND, count = count))
        }
    }

    private suspend fun search(query: String, zone: ZoneId): Pair<String, Int> {
        val terms = query.split(Regex("\\s+")).filter {
            it.isNotEmpty()
        }.take(MAX_TERMS).map { it.take(MAX_TERM_CHARS) }
        if (terms.isEmpty()) {
            val newest = notes.newest(MAX_RESULTS)
            if (newest.isEmpty()) return EverydayResults.NO_NOTES to 0
            return listing(EverydayResults.newest(newest.size), newest, emptyList(), zone) to newest.size
        }
        val found =
            notes.search(terms.maxBy { it.length }, MAX_CANDIDATES)
                .filter { n -> terms.all { t -> n.title.contains(t, ignoreCase = true) || n.body.contains(t, true) } }
                .sortedWith(
                    compareByDescending<Note> { n -> terms.any { n.title.contains(it, ignoreCase = true) } }
                        .thenByDescending { it.updatedAt }
                )
                .take(MAX_RESULTS)
        if (found.isEmpty()) return EverydayResults.noMatch(query) to 0
        return listing(EverydayResults.matches(query, found.size), found, terms, zone) to found.size
    }

    private fun listing(header: String, found: List<Note>, terms: List<String>, zone: ZoneId): String = header + "\n" +
        found.withIndex().joinToString("\n") { (i, note) ->
            val (excerpt, more) = excerpt(note.body, terms)
            EverydayResults.listEntry(i + 1, note, zone, excerpt, more)
        }

    /** About 300 characters around the first match, or the start; the second value counts what is left out. */
    internal fun excerpt(body: String, terms: List<String>): Pair<String, Int> {
        val text = body.replace(Regex("\\s+"), " ").trim()
        if (text.length <= EXCERPT_CHARS) return text to 0
        val hit = terms.mapNotNull { t -> text.indexOf(t, ignoreCase = true).takeIf { it >= 0 } }.minOrNull() ?: 0
        var start = (hit - EXCERPT_CHARS / 3).coerceIn(0, text.length - EXCERPT_CHARS)
        var end = start + EXCERPT_CHARS
        // Never cut a surrogate pair.
        if (start > 0 && text[start].isLowSurrogate()) start++
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        val shown = (if (start > 0) "…" else "") + text.substring(start, end) + (if (end < text.length) "…" else "")
        return shown to text.length - (end - start)
    }

    // ---- save_note ----

    private suspend fun saveNote(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val text = args.requireString("text")
        if (text.isBlank()) throw BadArgs(EverydayResults.TEXT_EMPTY)
        if (text.length > Note.MAX_BODY_CHARS) throw BadArgs(EverydayResults.TEXT_TOO_LONG)
        val givenTitle = args.string("title")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
        if (givenTitle != null &&
            givenTitle.length > Note.MAX_TITLE_CHARS
        ) {
            throw BadArgs(EverydayResults.TITLE_TOO_LONG)
        }
        val id = args.string("note_id")?.trim()?.takeIf { it.isNotEmpty() }
        val append = args.bool("append") ?: false
        if (append && id == null) throw BadArgs(EverydayResults.APPEND_NEEDS_ID)
        val existing = id?.let { notes.get(it) ?: throw BadArgs(EverydayResults.noNote(it)) }
        val title = givenTitle ?: existing?.title ?: titleOf(text)
        if (existing != null && append && existing.body.length + 1 + text.length > Note.MAX_BODY_CHARS) {
            throw BadArgs(EverydayResults.NOTE_TOO_LONG)
        }
        val secret = SensitiveContentFilter.isSensitive(title + "\n" + text)
        val preview =
            ToolPreview.NoteChange(title, text, id, append, if (secret) setOf(CommandRisk.SECRET) else emptySet())
        return ready(call, preview, if (secret) AskReason.LOOKS_SECRET else null) {
            val now = clock.now()
            val current = id?.let { notes.get(it) }
            if (id != null && current == null) return@ready ToolOutcome.error(EverydayResults.noNote(id))
            val (note, outcome, message) =
                when {
                    current == null -> {
                        val n =
                            Note(
                                ids.newId(),
                                title,
                                text,
                                context.conversationId,
                                context.replyMessageId,
                                createdAt = now,
                                updatedAt = now
                            )
                        Triple(n, SAVED, EverydayResults.saved(title, n.id))
                    }

                    append -> {
                        val n = current.copy(title = title, body = current.body + "\n" + text, updatedAt = now)
                        Triple(n, APPENDED, EverydayResults.appended(title, n.id))
                    }

                    else -> {
                        val n = current.copy(title = title, body = text, updatedAt = now)
                        Triple(n, REPLACED, EverydayResults.replaced(title, n.id))
                    }
                }
            notes.save(note)
            ToolOutcome(ToolRunStatus.OK, message, ToolDetails(outcome = outcome, itemId = note.id))
        }
    }

    // ---- remember ----

    private fun remember(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val content = args.requireString("content").replace(Regex("\\s+"), " ").trim()
        if (content.isEmpty()) throw BadArgs(EverydayResults.CONTENT_EMPTY)
        if (content.length > MAX_MEMORY_CHARS) throw BadArgs(EverydayResults.CONTENT_TOO_LONG)
        val typeName = args.requireString("type").trim()
        val type = MemoryType.entries.firstOrNull { it.name.equals(typeName, ignoreCase = true) }
            ?: throw BadArgs(EverydayResults.BAD_TYPE)
        return ready(call, ToolPreview.MemoryChange(content, type)) {
            val result =
                memory.propose(
                    content,
                    type,
                    context.memoryReviewMode,
                    context.conversationId,
                    context.questionMessageId
                )
            when (result) {
                is MemoryManager.Proposal.Saved ->
                    if (result.pending) {
                        done(EverydayResults.forReview(result.memory.content), PENDING_REVIEW)
                    } else {
                        done(EverydayResults.remembered(result.memory.content), REMEMBERED)
                    }

                is MemoryManager.Proposal.Known -> done(EverydayResults.known(result.existing.content), KNOWN)

                is MemoryManager.Proposal.Declined -> done(EverydayResults.DECLINED, DECLINED)

                is MemoryManager.Proposal.Forgotten -> done(EverydayResults.FORGOTTEN, FORGOTTEN)

                MemoryManager.Proposal.Sensitive -> done(EverydayResults.SENSITIVE, SENSITIVE)

                MemoryManager.Proposal.Empty -> ToolOutcome.error(EverydayResults.CONTENT_EMPTY)
            }
        }
    }

    private fun done(text: String, outcome: String) =
        ToolOutcome(ToolRunStatus.OK, text, ToolDetails(outcome = outcome))

    // ---- Helpers ----

    private fun ready(
        call: ToolCallRequest,
        preview: ToolPreview,
        askReason: AskReason? = null,
        run: suspend () -> ToolOutcome
    ) = Prepared.Ready(
        call,
        ToolCatalog.kind(call.name) ?: ToolKind.WRITE,
        preview,
        object : ToolJob {
            override suspend fun execute() = run()

            override suspend fun stop() = ToolOutcome(ToolRunStatus.CANCELLED, EverydayResults.STOPPED)
        },
        askReason
    )

    private fun invalid(call: ToolCallRequest, message: String) = Prepared.Invalid(call, ToolOutcome.error(message))

    companion object {
        const val MAX_RESULTS = 10
        const val MAX_CANDIDATES = 200
        const val MAX_TERMS = 8
        const val MAX_TERM_CHARS = 100
        const val EXCERPT_CHARS = 300
        const val TITLE_CHARS = 60
        const val MAX_MEMORY_CHARS = 200

        // Outcome codes stored in ToolDetails.outcome (PLAN §9.3.2).
        const val FOUND = "found"
        const val SAVED = "saved"
        const val APPENDED = "appended"
        const val REPLACED = "replaced"
        const val REMEMBERED = "remembered"
        const val PENDING_REVIEW = "pending_review"
        const val KNOWN = "known"
        const val DECLINED = "declined"
        const val FORGOTTEN = "forgotten"
        const val SENSITIVE = "sensitive"

        /** The first non-empty line, cut at a word to 60 characters. */
        fun titleOf(text: String): String {
            val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            if (line.length <= TITLE_CHARS) return line
            val cut = line.take(TITLE_CHARS - 1)
            val space = cut.lastIndexOf(' ')
            val end = if (space > TITLE_CHARS / 2) space else cut.length - if (cut.last().isHighSurrogate()) 1 else 0
            return cut.take(end).trimEnd() + "…"
        }
    }
}
