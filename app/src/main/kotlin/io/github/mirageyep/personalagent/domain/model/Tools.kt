package io.github.mirageyep.personalagent.domain.model

/** Whether a tool runs after asking, runs at once, or is not offered to models (PLAN §2.6). */
enum class ToolPolicy { ASK, AUTO, OFF }

/** What became of one tool call; stored with its result part. */
enum class ToolRunStatus { RUNNING, OK, ERROR, TIMED_OUT, DENIED, SKIPPED, CANCELLED, UNKNOWN, NOT_RUN }

/** What a tool can do, which sets its default policy. */
enum class ToolKind { READ, WRITE, RUN }

/** The coding tools of Phase 10a, in the order they are offered. Names are part of stored threads: never rename. */
object CodingTools {
    const val LIST_DIR = "list_dir"
    const val READ_FILE = "read_file"
    const val SEARCH_TEXT = "search_text"
    const val EDIT_FILE = "edit_file"
    const val WRITE_FILE = "write_file"
    const val RUN_SHELL = "run_shell"

    val kinds: Map<String, ToolKind> =
        linkedMapOf(
            LIST_DIR to ToolKind.READ,
            READ_FILE to ToolKind.READ,
            SEARCH_TEXT to ToolKind.READ,
            EDIT_FILE to ToolKind.WRITE,
            WRITE_FILE to ToolKind.WRITE,
            RUN_SHELL to ToolKind.RUN
        )

    val names: List<String> = kinds.keys.toList()

    fun defaultPolicy(kind: ToolKind): ToolPolicy = if (kind == ToolKind.READ) ToolPolicy.AUTO else ToolPolicy.ASK

    /** The policy in [settings], or the default for the tool's kind. Unknown tools are [ToolPolicy.OFF]. */
    fun policy(settings: AppSettings, name: String): ToolPolicy {
        val kind = kinds[name] ?: return ToolPolicy.OFF
        return settings.toolPolicies[name] ?: defaultPolicy(kind)
    }
}
