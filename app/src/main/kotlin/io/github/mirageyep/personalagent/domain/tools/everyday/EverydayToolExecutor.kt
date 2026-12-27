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
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.schedule.Repeat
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
import io.github.mirageyep.personalagent.domain.tools.UrlRisk
import io.github.mirageyep.personalagent.domain.tools.web.ContentKind
import io.github.mirageyep.personalagent.domain.tools.web.FetchFailure
import io.github.mirageyep.personalagent.domain.tools.web.HtmlText
import io.github.mirageyep.personalagent.domain.tools.web.PageText
import io.github.mirageyep.personalagent.domain.tools.web.UrlRefusal
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchException
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchFormat
import io.github.mirageyep.personalagent.domain.tools.web.WebPageCache
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher
import io.github.mirageyep.personalagent.domain.tools.web.WebText
import io.github.mirageyep.personalagent.domain.tools.web.WebUrl
import io.github.mirageyep.personalagent.domain.tools.web.WebUrlRules
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The everyday tools (PLAN §9.3.3): no Termux, only Cupcake's own data, the clock and the web. */
class EverydayToolExecutor(
    private val notes: NoteRepository,
    private val memory: MemoryManager,
    private val reminders: RemindersManager,
    private val web: WebPageFetcher,
    private val pages: WebPageCache,
    private val clock: Clock,
    private val ids: IdGenerator
) {
    fun specs(settings: AppSettings, scope: ToolScope): List<ToolSpec> = EverydaySchemas.all.filter { spec ->
        ToolCatalog.policy(settings, spec.name) != ToolPolicy.OFF && when (spec.name) {
            EverydayTools.SEARCH_NOTES, EverydayTools.SAVE_NOTE -> scope.notes
            EverydayTools.REMEMBER -> scope.memory
            else -> true
        }
    }

    suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared {
        if (call.name !in EverydayTools.names) return invalid(call, "there is no tool named \"${call.name}\".")
        return try {
            val args = ToolArgs.parse(call.argumentsJson)
            when (call.name) {
                EverydayTools.GET_TIME -> getTime(call, args, context)
                EverydayTools.WEB_FETCH -> webFetch(call, args, context)
                EverydayTools.SEARCH_NOTES -> searchNotes(call, args, context)
                EverydayTools.SAVE_NOTE -> saveNote(call, args, context)
                EverydayTools.CREATE_REMINDER -> createReminder(call, args, context)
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

    // ---- web_fetch ----

    private fun webFetch(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val raw = args.requireString("url").trim()
        val offset = args.int("offset") ?: 0
        if (offset < 0) throw BadArgs("offset must be 0 or more.")
        val url =
            when (val checked = WebUrlRules.check(raw, context.webLocalAddresses)) {
                is WebUrl.Ok -> checked

                is WebUrl.Refused ->
                    throw BadArgs(
                        when (checked.reason) {
                            UrlRefusal.SCHEME -> EverydayResults.WEB_SCHEME
                            UrlRefusal.USER_INFO -> EverydayResults.WEB_USER_INFO
                            UrlRefusal.LOCAL -> EverydayResults.webLocal(raw)
                            UrlRefusal.INVALID -> EverydayResults.webInvalid(raw)
                        }
                    )
            }
        val known = url.url in context.knownUrls
        val cached = offset > 0 && pages.get(url.url) != null
        val risks =
            buildSet {
                if (!url.https) add(UrlRisk.NOT_ENCRYPTED)
                if (url.local) add(UrlRisk.LOCAL_ADDRESS)
                if (sendsData(url.url)) add(UrlRisk.SENDS_DATA)
                if (!known) add(UrlRisk.NEW_ADDRESS)
            }
        return ready(call, ToolPreview.Web(url.url, cached, risks), if (known) null else AskReason.NEW_ADDRESS) {
            val page =
                (if (offset > 0) pages.get(url.url) else null)
                    ?: when (val read = download(url, context.webLocalAddresses)) {
                        is Download.Page -> read.page.also { pages.put(url.url, it) }
                        is Download.Failed -> return@ready read.outcome
                    }
            if (offset > page.text.length || (offset > 0 && offset == page.text.length)) {
                return@ready ToolOutcome.error(EverydayResults.webOffset(offset, page.text.length))
            }
            ToolOutcome(
                ToolRunStatus.OK,
                WebFetchFormat.format(page, offset),
                ToolDetails(url = page.finalUrl, chars = page.text.length, truncated = page.truncated)
            )
        }
    }

    private sealed interface Download {
        data class Page(val page: PageText) : Download

        data class Failed(val outcome: ToolOutcome) : Download
    }

    private suspend fun download(url: WebUrl.Ok, allowLocal: Boolean): Download {
        val fetched =
            try {
                web.fetch(url.url, allowLocal)
            } catch (e: WebFetchException) {
                val host = url.host
                val message =
                    when (e.failure) {
                        FetchFailure.DNS -> EverydayResults.webDns(host)
                        FetchFailure.BLOCKED_ADDRESS -> EverydayResults.webLocal(url.url)
                        FetchFailure.LAN_PERMISSION -> EverydayResults.WEB_LAN_PERMISSION
                        FetchFailure.BLOCKED_REDIRECT -> EverydayResults.webRedirectLocal(e.detail ?: url.url)
                        FetchFailure.TOO_MANY_REDIRECTS -> EverydayResults.WEB_TOO_MANY_REDIRECTS
                        FetchFailure.CONNECT -> EverydayResults.webConnect(host)
                        FetchFailure.TIMEOUT -> EverydayResults.webTimeout(host)
                        FetchFailure.TLS -> EverydayResults.webTls(host)
                    }
                return Download.Failed(ToolOutcome.error(message, ToolDetails(url = url.url)))
            }
        val details = ToolDetails(url = fetched.finalUrl)
        if (fetched.status !in 200..299) {
            return Download.Failed(ToolOutcome.error(EverydayResults.webStatus(fetched.status), details))
        }
        val kind =
            WebText.kindOf(fetched.contentType)
                ?: if (fetched.bodySkipped) {
                    ContentKind.BINARY
                } else {
                    WebText.sniff(
                        fetched.bytes.copyOf(minOf(fetched.bytes.size, SNIFF_BYTES))
                    )
                }
        val mediaType = WebText.mediaType(fetched.contentType)
        when (kind) {
            ContentKind.PDF -> {
                val size = fetched.contentLength?.takeIf { it > 0 } ?: fetched.bytes.size.toLong().takeIf { it > 0 }
                return Download.Failed(
                    ToolOutcome.error(EverydayResults.webPdf(fetched.finalUrl, size?.let(::megabytes)), details)
                )
            }

            ContentKind.BINARY ->
                return Download.Failed(
                    ToolOutcome.error(EverydayResults.webBinary(fetched.finalUrl, mediaType ?: "not text"), details)
                )

            else -> Unit
        }
        val chinese = Locale.getDefault().language == "zh"
        val decoded = WebText.decode(fetched.bytes, fetched.contentType, kind, chinese, fetched.truncated)
        val page =
            if (kind == ContentKind.HTML) {
                val html = HtmlText.convert(decoded, fetched.finalUrl)
                PageText(url.url, fetched.finalUrl, html.title, mediaType ?: "text/html", html.text, fetched.truncated)
            } else {
                val text = decoded.replace("\r\n", "\n").take(HtmlText.MAX_CHARS)
                PageText(url.url, fetched.finalUrl, null, mediaType, text, fetched.truncated)
            }
        return Download.Page(page)
    }

    /** "1.2 MB", "340 KB". */
    private fun megabytes(bytes: Long): String = if (bytes >=
        1_000_000
    ) {
        String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    } else {
        "${(bytes + 999) / 1000} KB"
    }

    /** A query, or a path segment long enough to carry data. */
    private fun sendsData(url: String): Boolean {
        val afterHost = url.substringAfter("://").substringAfter('/', "")
        if ('?' in afterHost) return true
        return afterHost.split('/').any { it.length >= LONG_SEGMENT }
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

    // ---- create_reminder ----

    private suspend fun createReminder(call: ToolCallRequest, args: ToolArgs, context: ToolContext): Prepared {
        val text = args.requireString("text").replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) throw BadArgs(EverydayResults.TEXT_EMPTY)
        if (text.length > Reminder.MAX_TEXT_CHARS) throw BadArgs(EverydayResults.REMINDER_TEXT_TOO_LONG)
        val dueText = args.string("due_at")?.trim()?.takeIf { it.isNotEmpty() }
        val minutes = args.int("in_minutes")
        if ((dueText == null) == (minutes == null)) throw BadArgs(EverydayResults.REMINDER_ONE_OF)
        val now = clock.now()
        val given =
            if (minutes != null) {
                if (minutes !in 1..MAX_REMINDER_MINUTES) throw BadArgs(EverydayResults.REMINDER_MINUTES)
                Instant.ofEpochMilli(now + minutes * 60_000L)
            } else {
                TimeText.parseDue(dueText!!, context.zone) ?: throw BadArgs(EverydayResults.REMINDER_FORMAT)
            }
        val repeat =
            args.string("repeat")?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                Repeat.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: throw BadArgs(EverydayResults.REMINDER_REPEAT)
            }
        val ahead = given.toEpochMilli() - now
        if (ahead < MIN_AHEAD_MS) {
            throw BadArgs(EverydayResults.reminderPassed(TimeText.weekdayTime(now, context.zone), context.zone.id))
        }
        if (ahead > MAX_AHEAD_MS) throw BadArgs(EverydayResults.REMINDER_TOO_FAR)
        if (reminders.pendingCount() >= Reminder.MAX_PENDING) throw BadArgs(EverydayResults.REMINDER_FULL)
        val recurrence = repeat?.from(given.atZone(context.zone).toLocalDateTime())
        // The first match from then on: a Saturday is none for "weekdays". A recurrence has no seconds.
        val from = maxOf(given.truncatedTo(ChronoUnit.MINUTES).minusMillis(1), Instant.ofEpochMilli(now))
        val due = recurrence?.next(from, context.zone) ?: given
        val dueAt = due.toEpochMilli()
        val secret = SensitiveContentFilter.isSensitive(text)
        val preview =
            ToolPreview.ReminderChange(
                text,
                dueAt,
                context.zone.id,
                if (secret) setOf(CommandRisk.SECRET) else emptySet(),
                recurrence
            )
        return ready(call, preview, if (secret) AskReason.LOOKS_SECRET else null) {
            val created =
                reminders.create(text, due, context.zone, context.conversationId, context.replyMessageId, recurrence)
            val r = created.reminder
            val message =
                EverydayResults.reminderSet(
                    TimeText.due(r.dueAt, context.zone),
                    context.zone.id,
                    TimeText.relative(clock.now(), r.dueAt),
                    r.text
                ) + recurrence?.let(EverydayResults::reminderRepeats).orEmpty() +
                    (if (created.exact) "" else EverydayResults.REMINDER_INEXACT) +
                    (if (created.notificationsOn) "" else EverydayResults.REMINDER_BLOCKED)
            ToolOutcome(ToolRunStatus.OK, message, ToolDetails(outcome = SET, itemId = r.id, dueAt = r.dueAt))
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
        const val SNIFF_BYTES = 4_096
        const val MAX_REMINDER_MINUTES = 525_600
        const val MIN_AHEAD_MS = 30_000L
        const val MAX_AHEAD_MS = 366L * 24 * 60 * 60 * 1000
        const val SET = "set"
        const val LONG_SEGMENT = 64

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
