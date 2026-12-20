package io.github.mirageyep.personalagent.domain.tools.coding

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.BadArgs
import io.github.mirageyep.personalagent.domain.tools.CommandRisks
import io.github.mirageyep.personalagent.domain.tools.DiffResult
import io.github.mirageyep.personalagent.domain.tools.LineDiff
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.TextEdit
import io.github.mirageyep.personalagent.domain.tools.ToolArgs
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolDetails
import io.github.mirageyep.personalagent.domain.tools.ToolJob
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.shell.ShellEnvelope
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import kotlin.io.encoding.Base64

/** The six coding tools (PLAN §9.2.3), each a command of the wrapper script run in Termux. */
class CodingToolExecutor(private val shell: ShellRunner, private val ids: IdGenerator, private val clock: Clock) {
    fun specs(settings: AppSettings): List<ToolSpec> =
        ToolSchemas.all.filter { CodingTools.policy(settings, it.name) != ToolPolicy.OFF }

    suspend fun status(): ShellStatus = shell.status()

    suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared {
        val kind = CodingTools.kinds[call.name] ?: return invalid(call, "there is no tool named \"${call.name}\".")
        return try {
            val args = ToolArgs.parse(call.argumentsJson)
            val files = Files(context.workspace)
            when (call.name) {
                CodingTools.LIST_DIR -> listDir(call, kind, args, files)
                CodingTools.READ_FILE -> readFile(call, kind, args, files)
                CodingTools.SEARCH_TEXT -> searchText(call, kind, args, files)
                CodingTools.EDIT_FILE -> editFile(call, kind, args, files)
                CodingTools.WRITE_FILE -> writeFile(call, kind, args, files)
                else -> runShell(call, kind, args, files, context.maxTimeoutSec)
            }
        } catch (e: BadArgs) {
            invalid(call, e.message.orEmpty())
        } catch (e: OpFailed) {
            Prepared.Invalid(call, e.outcome)
        } catch (e: ShellUnavailable) {
            Prepared.Invalid(call, unavailable(e))
        }
    }

    // ---- Tools ----

    private fun listDir(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files): Prepared {
        val path = args.string("path")?.takeIf { it.isNotBlank() }?.let { ToolPaths.check(it) } ?: "."
        val depth = args.int("depth") ?: 1
        if (depth !in 1..4) throw BadArgs("depth must be 1 to 4.")
        val glob = args.string("glob")?.takeIf { it.isNotBlank() }?.let { ToolPaths.check(it, "glob") }.orEmpty()
        return ready(call, kind, ToolPreview.Read(call.name, f.display(path))) {
            val e = op(f.args("list", path, depth.toString(), glob)).check(path, f.workspace)
            ToolOutcome(ToolRunStatus.OK, ResultFormat.listing(path, e.text(0), e.int("count") ?: 0, MAX_ENTRIES))
        }
    }

    private fun readFile(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files): Prepared {
        val path = ToolPaths.check(args.requireString("path"))
        val offset = args.int("offset") ?: 1
        if (offset < 1) throw BadArgs("offset counts from 1.")
        val limit = args.int("limit") ?: MAX_READ_LINES
        if (limit !in 1..MAX_READ_LINES) throw BadArgs("limit must be 1 to $MAX_READ_LINES.")
        return ready(call, kind, ToolPreview.Read(call.name, f.display(path))) {
            val e = op(f.args("read", path, offset.toString(), limit.toString(), MAX_READ_BYTES.toString()))
                .check(path, f.workspace)
            if (e.status == "binary") {
                ToolOutcome.error(
                    "$path is a binary file (${ResultFormat.size(e.long("size") ?: 0)}); it cannot be shown."
                )
            } else {
                ToolOutcome(ToolRunStatus.OK, numbered(path, e, offset), ToolDetails(path = path))
            }
        }
    }

    private fun numbered(path: String, e: ShellEnvelope, offset: Int): String {
        val total = e.int("lines") ?: 0
        if (total == 0) return "[$path is empty.]"
        if (offset > total) return "[$path has ${ResultFormat.lines(total)}; offset $offset is past the end.]"
        val raw = e.payloads.firstOrNull() ?: ByteArray(0)
        val text = raw.decodeToString()
        var lines = LineDiff.lines(text)
        // A cut at the byte limit leaves half a line; show it only when it is all there is.
        if (raw.size >= MAX_READ_BYTES && !text.endsWith('\n') && lines.size > 1 && offset - 1 + lines.size < total) {
            lines = lines.dropLast(1)
        }
        val last = offset + lines.size - 1
        return buildString {
            lines.forEachIndexed { i, line ->
                if (i > 0) append('\n')
                append((offset + i).toString().padStart(6)).append('\t')
                if (line.length >
                    MAX_LINE_CHARS
                ) {
                    append(line, 0, MAX_LINE_CHARS).append(" [line cut]")
                } else {
                    append(line)
                }
            }
            if (last < total) {
                append("\n[$path: lines $offset–$last of $total. Call read_file with offset=${last + 1} to read more.]")
            }
        }
    }

    private fun searchText(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files): Prepared {
        val pattern = args.requireString("pattern")
        if (pattern.isEmpty()) throw BadArgs("pattern is empty.")
        if (pattern.length > MAX_PATTERN_CHARS || '\n' in pattern) throw BadArgs("pattern must be one line.")
        val path = args.string("path")?.takeIf { it.isNotBlank() }?.let { ToolPaths.check(it) } ?: "."
        val glob = args.string("glob")?.takeIf { it.isNotBlank() }?.let { ToolPaths.check(it, "glob") }.orEmpty()
        val regex = args.bool("regex") ?: false
        val icase = args.bool("ignore_case") ?: false
        return ready(call, kind, ToolPreview.Read(call.name, f.display(path))) {
            val e = op(f.args("search", path, pattern, regex.flag(), icase.flag(), glob, MAX_MATCHES.toString()))
                .check(path, f.workspace)
            ToolOutcome(ToolRunStatus.OK, ResultFormat.matches(e.text(0), e.int("count") ?: 0, MAX_MATCHES, pattern))
        }
    }

    private suspend fun editFile(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files): Prepared {
        val path = ToolPaths.check(args.requireString("path"))
        val oldText = args.requireString("old_text")
        val newText = args.requireString("new_text")
        val all = args.bool("replace_all") ?: false
        val loaded = load(f, path) ?: throw BadArgs("$path was not found. Use write_file to create a file.")
        val bytes = loaded.bytes ?: throw BadArgs("$path is larger than 128 KB; edit_file cannot change it.")
        val text = strictUtf8(bytes) ?: throw BadArgs("$path is not UTF-8 text; edit_file cannot change it.")
        val edit =
            when (val r = TextEdit.apply(text, oldText, newText, all)) {
                is TextEdit.Result.Failed -> throw BadArgs(r.message)
                is TextEdit.Result.Ok -> r
            }
        val newBytes = edit.text.encodeToByteArray()
        if (newBytes.size > MAX_FILE_BYTES) throw BadArgs("the edited file would be larger than 128 KB.")
        val diff = LineDiff.diff(text, edit.text)
        val preview =
            ToolPreview.FileChange(
                f.display(path),
                newFile = false,
                diff = diff,
                lines = LineDiff.lines(edit.text).size,
                bytes = newBytes.size,
                risks = CommandRisks.ofContent(newText)
            )
        return ready(call, kind, preview) {
            write(f, path, loaded.sha, newBytes)
            val times = if (edit.count == 1) "1 occurrence" else "${edit.count} occurrences"
            ToolOutcome(
                ToolRunStatus.OK,
                "Edited $path: replaced $times (+${diff.added} −${diff.removed} lines).",
                ToolDetails(path = path, added = diff.added, removed = diff.removed)
            )
        }
    }

    private suspend fun writeFile(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files): Prepared {
        val path = ToolPaths.check(args.requireString("path"))
        val content = args.requireString("content")
        val newBytes = content.encodeToByteArray()
        if (newBytes.size > MAX_FILE_BYTES) throw BadArgs("content is larger than 128 KB.")
        val loaded = load(f, path)
        val oldText = loaded?.bytes?.let(::strictUtf8)
        val newLines = LineDiff.lines(content).size
        val diff =
            when {
                loaded == null -> LineDiff.diff("", content)

                oldText != null -> LineDiff.diff(oldText, content)

                // Too large or not text: only the new size can be shown.
                else -> DiffResult(emptyList(), newLines, 0, 0, newLines, summaryOnly = true)
            }
        val preview =
            ToolPreview.FileChange(
                f.display(path),
                newFile = loaded == null,
                diff = diff,
                lines = newLines,
                bytes = newBytes.size,
                risks = CommandRisks.ofContent(content)
            )
        return ready(call, kind, preview) {
            write(f, path, loaded?.sha ?: ABSENT, newBytes)
            val what = "${ResultFormat.lines(newLines)}, ${ResultFormat.size(newBytes.size.toLong())}"
            val text =
                when {
                    loaded == null -> "Created $path ($what)."

                    oldText != null -> "Replaced $path ($what; it had ${ResultFormat.lines(
                        LineDiff.lines(oldText).size
                    )})."

                    else -> "Replaced $path ($what)."
                }
            ToolOutcome(ToolRunStatus.OK, text, ToolDetails(path = path, added = diff.added, removed = diff.removed))
        }
    }

    private fun runShell(call: ToolCallRequest, kind: ToolKind, args: ToolArgs, f: Files, maxSec: Int): Prepared {
        val command = args.requireString("command")
        if (command.isBlank()) throw BadArgs("command is empty.")
        if (command.encodeToByteArray().size > MAX_COMMAND_BYTES) {
            throw BadArgs("command is longer than 16 KB. Write a script with write_file and run that.")
        }
        val workdir = args.string("workdir")?.takeIf { it.isNotBlank() }?.let { ToolPaths.check(it, "workdir") } ?: "."
        val max = maxSec.coerceIn(1, MAX_TIMEOUT_SEC)
        val timeout = (args.int("timeout_seconds") ?: minOf(DEFAULT_TIMEOUT_SEC, max)).coerceIn(1, max)
        val id = ids.newId()
        val preview = ToolPreview.Command(command, f.display(workdir), timeout, CommandRisks.ofCommand(command))
        return Prepared.Ready(call, kind, preview, RunJob(f, workdir, timeout, id, command))
    }

    private inner class RunJob(
        val f: Files,
        val workdir: String,
        val timeout: Int,
        val id: String,
        val command: String
    ) : ToolJob {
        private var startedAt = 0L

        override suspend fun execute(): ToolOutcome = guarded {
            startedAt = clock.now()
            val e = op(
                f.args("run", workdir, timeout.toString(), id, command),
                timeoutMs = (timeout + RUN_GRACE_SEC) * 1000L,
                id = id
            ).check(workdir, f.workspace)
            val exit = e.int("exit")
            val timedOut = e.values["timed_out"] == "1"
            val ms = e.long("ms") ?: (clock.now() - startedAt)
            val out = e.text(0)
            val err = e.text(1)
            val head =
                if (timedOut) {
                    "exit_code: $exit (stopped at the $timeout s time limit)"
                } else {
                    "exit_code: $exit (after ${ResultFormat.seconds(ms)})"
                }
            val truncated = (e.long("out_bytes") ?: 0) > out.length || (e.long("err_bytes") ?: 0) > err.length
            ToolOutcome(
                if (timedOut) ToolRunStatus.TIMED_OUT else ToolRunStatus.OK,
                "$head\nstdout:\n${out.ifEmpty { "(empty)\n" }}stderr:\n${err.ifEmpty { "(empty)\n" }}".trimEnd(),
                ToolDetails(exitCode = exit, durationMs = ms, truncated = truncated)
            )
        }

        override suspend fun stop(): ToolOutcome {
            val partial = runCatching { shell.stop(id) }.getOrNull()?.let { ShellEnvelope.parse(it.stdout) }
            val ms = if (startedAt == 0L) 0 else clock.now() - startedAt
            val out = partial?.text(0).orEmpty()
            val err = partial?.text(1).orEmpty()
            val text = buildString {
                append("Stopped by the user after ${ResultFormat.seconds(ms)}.")
                if (out.isNotEmpty()) append("\nstdout:\n").append(out.trimEnd())
                if (err.isNotEmpty()) append("\nstderr:\n").append(err.trimEnd())
            }
            return ToolOutcome(ToolRunStatus.CANCELLED, text, ToolDetails(durationMs = ms))
        }
    }

    // ---- Shell helpers ----

    private inner class Files(val workspace: Workspace) {
        fun args(op: String, vararg rest: String) = listOf(op, workspace.root, workspace.project.orEmpty()) + rest

        fun display(path: String) = ToolPaths.display(workspace.display, path)
    }

    private class OpFailed(val outcome: ToolOutcome) : Exception(outcome.content)

    private class Loaded(val sha: String, val bytes: ByteArray?)

    private suspend fun op(
        args: List<String>,
        stdin: String? = null,
        timeoutMs: Long = FILE_TIMEOUT_MS,
        id: String = ids.newId()
    ): ShellEnvelope {
        val result = shell.run(ShellRequest(id, args, stdin, timeoutMs))
        return ShellEnvelope.parse(result.stdout)
            ?: throw OpFailed(
                ToolOutcome.error(
                    "the Termux helper failed" +
                        result.stderr.trim().take(300).let { if (it.isEmpty()) "." else ": $it" }
                )
            )
    }

    private fun ShellEnvelope.check(path: String, ws: Workspace): ShellEnvelope {
        if (status != "error") return this
        val detail = text(0).trim()
        val message =
            when (code) {
                "outside_workspace" -> "$path is outside the workspace (${ws.root})."
                "not_found" -> "$path was not found."
                "is_directory" -> "$path is a folder."
                "not_directory" -> "$path is not a folder."
                "not_regular" -> "$path is not a regular file."
                "changed" -> "$path changed since it was read; read it again."
                "bad_root" -> "the workspace folder ${ws.root} cannot be used. $detail".trim()
                else -> detail.ifEmpty { "the Termux helper reported $code." }
            }
        throw OpFailed(ToolOutcome.error(message))
    }

    /** The whole file in chunks, or null when it does not exist. [Loaded.bytes] is null above the size limit. */
    private suspend fun load(f: Files, path: String): Loaded? {
        val first = op(f.args("chunk", path, "0", CHUNK_BYTES.toString()))
        if (first.code == "not_found") return null
        first.check(path, f.workspace)
        val sha = first.values["sha256"].orEmpty()
        val size = first.long("size") ?: 0
        if (size > MAX_FILE_BYTES) return Loaded(sha, null)
        var bytes = first.payloads.firstOrNull() ?: ByteArray(0)
        while (bytes.size < size) {
            val next = op(f.args("chunk", path, bytes.size.toString(), CHUNK_BYTES.toString())).check(path, f.workspace)
            val part = next.payloads.firstOrNull() ?: ByteArray(0)
            if (next.values["sha256"] != sha ||
                part.isEmpty()
            ) {
                throw OpFailed(ToolOutcome.error("$path changed while it was read; try again."))
            }
            bytes += part
        }
        return Loaded(sha, bytes)
    }

    private suspend fun write(f: Files, path: String, expected: String, bytes: ByteArray) {
        val e = op(f.args("write", path, expected), stdin = Base64.encode(bytes)).check(path, f.workspace)
        if (e.values["sha256"] !=
            sha256(bytes)
        ) {
            throw OpFailed(ToolOutcome.error("$path could not be verified after writing."))
        }
    }

    private fun ready(call: ToolCallRequest, kind: ToolKind, preview: ToolPreview, run: suspend () -> ToolOutcome) =
        Prepared.Ready(
            call,
            kind,
            preview,
            object : ToolJob {
                override suspend fun execute() = guarded { run() }

                override suspend fun stop() = ToolOutcome(ToolRunStatus.CANCELLED, "Stopped by the user.")
            }
        )

    private suspend fun guarded(block: suspend () -> ToolOutcome): ToolOutcome = try {
        block()
    } catch (e: OpFailed) {
        e.outcome
    } catch (e: ShellUnavailable) {
        unavailable(e)
    }

    private fun invalid(call: ToolCallRequest, message: String) = Prepared.Invalid(call, ToolOutcome.error(message))

    companion object {
        const val MAX_ENTRIES = 500
        const val MAX_READ_LINES = 2_000
        const val MAX_READ_BYTES = 40 * 1024
        const val MAX_LINE_CHARS = 2_000
        const val MAX_MATCHES = 100
        const val MAX_PATTERN_CHARS = 1_000

        /** 128 KB keeps a write's intent, whose stdin is base64, well under Android's 1 MB binder limit. */
        const val MAX_FILE_BYTES = 128 * 1024
        const val MAX_COMMAND_BYTES = 16 * 1024
        const val DEFAULT_TIMEOUT_SEC = 60
        const val MAX_TIMEOUT_SEC = 600
        private const val CHUNK_BYTES = 64 * 1024
        private const val FILE_TIMEOUT_MS = 30_000L
        private const val RUN_GRACE_SEC = 15
        private const val ABSENT = "absent"

        private fun Boolean.flag() = if (this) "1" else "0"

        fun strictUtf8(bytes: ByteArray): String? = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            null
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** What the model is told when Termux cannot be reached; the loop then pauses for the user. */
        fun unavailable(e: ShellUnavailable): ToolOutcome {
            val reason =
                when (e.failure) {
                    ShellFailure.NEEDS_PERMISSION -> "Cupcake is not allowed to run commands in Termux"
                    ShellFailure.EXTERNAL_APPS_OFF -> "Termux does not accept commands from apps yet"
                    ShellFailure.NOT_SET_UP -> "Termux is not set up yet; it must be opened once"
                    ShellFailure.NO_ANSWER -> "Termux did not answer"
                    ShellFailure.START_FAILED -> "Termux could not be started"
                    ShellFailure.REJECTED -> "Termux refused the command"
                }
            return ToolOutcome(
                ToolRunStatus.ERROR,
                "Error: $reason. The user has to fix this in Termux; do not retry until they say so.",
                ToolDetails(failure = e.failure.name)
            )
        }
    }
}
