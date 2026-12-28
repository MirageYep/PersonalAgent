package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.Serializable

/** One call a model asked for. [argumentsJson] is as the model wrote it and may be invalid or cut off. */
data class ToolCallRequest(val callId: String, val name: String, val argumentsJson: String)

/**
 * Where the coding tools work: [root] is the workspace in Termux ("~/cupcake"), [project] an optional folder inside it
 * ("demo"). File tools cannot leave [root].
 */
data class Workspace(val root: String, val project: String? = null) {
    /** The project folder as the user sees it, for example "~/cupcake/demo". */
    val display: String get() = project?.let { "${root.trimEnd('/')}/$it" } ?: root

    companion object {
        private const val MAX_PROJECT_CHARS = 100

        /** A folder name inside the workspace: relative, without "..", NUL or line breaks. */
        fun isValidProject(name: String): Boolean = name.isNotBlank() && name.length <= MAX_PROJECT_CHARS &&
            !name.startsWith("/") && !name.startsWith("~") && name.none {
                it == '\u0000' || it == '\n' || it == '\r'
            } &&
            name.split('/').none { it == ".." || it == "." }

        /** A workspace root: absolute or in the home folder, but not the home folder or "/" itself. */
        fun isValidRoot(root: String): Boolean {
            val r = root.trim().trimEnd('/')
            if (r.isEmpty() || r == "~" || r.none { it != '/' }) return false
            if (!r.startsWith("~/") && !r.startsWith("/")) return false
            return r.none { it == '\u0000' || it == '\n' || it == '\r' } && r.split('/').none { it == ".." }
        }
    }
}

data class ToolContext(
    val conversationId: String,
    val workspace: Workspace,
    val maxTimeoutSec: Int,
    /** The tools this request offers; a call to any other is refused. */
    val offered: Set<String> = emptySet(),
    /** The reply being written: notes and reminders link to it. */
    val replyMessageId: String? = null,
    /** The user message it answers: memories cite it. */
    val questionMessageId: String? = null,
    /** The user's time zone. */
    val zone: ZoneId = ZoneOffset.UTC,
    val memoryReviewMode: MemoryReviewMode = MemoryReviewMode.AUTO,
    /** `AppSettings.webFetchLocalNetwork`. */
    val webLocalAddresses: Boolean = false,
    /** Web addresses that appear in the chat (§9.3.4). */
    val knownUrls: Set<String> = emptySet()
)

/** What one request may offer, decided by the coordinator (PLAN §9.3.1). */
data class ToolScope(
    /** Terminal mode on, the model can use tools and Termux is ready. */
    val coding: Boolean,
    /** Everyday tools on and the model can use tools. */
    val everyday: Boolean,
    /** Not incognito. */
    val notes: Boolean,
    /** The chat may learn. */
    val memory: Boolean
)

/** Why a call asks although its policy or a thread grant would let it run (PLAN §9.3.11). */
enum class AskReason {
    /** The chat contains text from the web, and the tool saves or changes something. */
    WEB_CONTENT,

    /** The text to save looks like a password, key or card number. */
    LOOKS_SECRET,

    /** `web_fetch` for an address that does not appear in the chat. */
    NEW_ADDRESS
}

/** Labels on approval cards. Heuristics only: never a security boundary. */
enum class CommandRisk { DELETES, INSTALLS, NETWORK, SECRET }

/** Labels on a web page's approval card (PLAN §9.3.4). */
enum class UrlRisk { NOT_ENCRYPTED, LOCAL_ADDRESS, SENDS_DATA, NEW_ADDRESS }

/** What an approval card shows: exactly what will run or be written. */
sealed interface ToolPreview {
    data class Command(val command: String, val workdir: String, val timeoutSec: Int, val risks: Set<CommandRisk>) :
        ToolPreview

    data class FileChange(
        /** As the user sees it, for example "~/cupcake/demo/main.py". */
        val path: String,
        val newFile: Boolean,
        val diff: DiffResult,
        val lines: Int,
        val bytes: Int,
        val risks: Set<CommandRisk>
    ) : ToolPreview

    /** Shown only when a reading tool is set to ask. */
    data class Read(val tool: String, val path: String) : ToolPreview

    /** A note `save_note` would create ([noteId] null) or change. */
    data class NoteChange(
        val title: String,
        val text: String,
        val noteId: String?,
        val append: Boolean,
        val risks: Set<CommandRisk>
    ) : ToolPreview

    /** A statement `remember` would save. */
    data class MemoryChange(val content: String, val type: MemoryType) : ToolPreview

    /** A reminder `create_reminder` would set, due at [dueAt] (epoch milliseconds) in [zone]. */
    data class ReminderChange(
        val text: String,
        val dueAt: Long,
        val zone: String,
        val risks: Set<CommandRisk>,
        val repeat: Recurrence? = null
    ) : ToolPreview

    /** A page `web_fetch` would download; [cached] when it was read moments ago and nothing is downloaded. */
    data class Web(val url: String, val cached: Boolean, val risks: Set<UrlRisk>) : ToolPreview
}

/** The work a prepared call will do; made by the executor that prepared it. */
interface ToolJob {
    /** Runs exactly what the preview showed. Cancellable. */
    suspend fun execute(): ToolOutcome

    /** After cancellation: ends what still runs and returns a [ToolRunStatus.CANCELLED] outcome. */
    suspend fun stop(): ToolOutcome
}

sealed interface Prepared {
    val call: ToolCallRequest

    data class Ready(
        override val call: ToolCallRequest,
        val kind: ToolKind,
        val preview: ToolPreview,
        val job: ToolJob,
        /** Set by the tool when this call must ask whatever the policy says. */
        val askReason: AskReason? = null
    ) : Prepared

    /** Not run: unknown tool, bad arguments, a path outside the workspace, too large. */
    data class Invalid(override val call: ToolCallRequest, val outcome: ToolOutcome) : Prepared
}

/** Stored with a result as `tool_result_json`, for the cards. */
@Serializable
data class ToolDetails(
    val exitCode: Int? = null,
    val durationMs: Long? = null,
    val path: String? = null,
    val added: Int? = null,
    val removed: Int? = null,
    val truncated: Boolean = false,
    /** Set when Termux could not be reached, so the loop pauses: a `ShellFailure` name. */
    val failure: String? = null,
    /** Everyday tools: what happened, for the card (PLAN §9.3.2), for example "saved" or "pending_review". */
    val outcome: String? = null,
    /** How many items were found. */
    val count: Int? = null,
    /** The note or reminder the call made or changed. */
    val itemId: String? = null,
    /** A reminder's time (epoch milliseconds). */
    val dueAt: Long? = null,
    /** The page's final address. */
    val url: String? = null,
    /** The page's text length. */
    val chars: Int? = null
)

/** A tool's answer. [content] is exactly what the model gets back and is never empty. */
data class ToolOutcome(val status: ToolRunStatus, val content: String, val details: ToolDetails = ToolDetails()) {
    val isError: Boolean get() = status != ToolRunStatus.OK

    companion object {
        fun error(message: String, details: ToolDetails = ToolDetails()) =
            ToolOutcome(ToolRunStatus.ERROR, "Error: $message", details)
    }
}

/** Why coding tools are not offered in a thread that has them on. */
enum class ToolBlock {
    MODEL_HAS_NO_TOOLS,
    ALL_TOOLS_OFF,
    TERMUX_NOT_INSTALLED,
    TERMUX_UNSUPPORTED,
    TERMUX_TOO_OLD,
    TERMUX_PERMISSION
}

interface ToolExecutor {
    /** Offered tools in catalog order; tools that are off or outside [scope] are left out. */
    fun specs(settings: AppSettings, scope: ToolScope): List<ToolSpec>

    suspend fun status(): ShellStatus

    /** Checks the arguments and reads what the preview needs. Changes nothing. */
    suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared
}
