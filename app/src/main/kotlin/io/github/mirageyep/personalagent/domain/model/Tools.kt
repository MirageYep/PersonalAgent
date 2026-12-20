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

/** The everyday tools of Phase 10b (PLAN §9.3.3), in the order they are offered. Names are part of stored threads. */
object EverydayTools {
    const val GET_TIME = "get_time"
    const val WEB_FETCH = "web_fetch"
    const val SEARCH_NOTES = "search_notes"
    const val SAVE_NOTE = "save_note"
    const val CREATE_REMINDER = "create_reminder"
    const val REMEMBER = "remember"

    val names: List<String> = listOf(GET_TIME, WEB_FETCH, SEARCH_NOTES, SAVE_NOTE, CREATE_REMINDER, REMEMBER)
}

/**
 * Every client tool, coding then everyday, in the order they are offered (PLAN §9.3.2). Everyday tools that only change
 * Cupcake's own data run without asking by default; reading a web page asks (DEC-020).
 */
object ToolCatalog {
    data class Info(val name: String, val kind: ToolKind, val defaultPolicy: ToolPolicy)

    val all: Map<String, Info> =
        LinkedHashMap<String, Info>().apply {
            CodingTools.kinds.forEach { (name, kind) -> put(name, Info(name, kind, CodingTools.defaultPolicy(kind))) }
            listOf(
                Info(EverydayTools.GET_TIME, ToolKind.READ, ToolPolicy.AUTO),
                Info(EverydayTools.WEB_FETCH, ToolKind.READ, ToolPolicy.ASK),
                Info(EverydayTools.SEARCH_NOTES, ToolKind.READ, ToolPolicy.AUTO),
                Info(EverydayTools.SAVE_NOTE, ToolKind.WRITE, ToolPolicy.AUTO),
                Info(EverydayTools.CREATE_REMINDER, ToolKind.WRITE, ToolPolicy.AUTO),
                Info(EverydayTools.REMEMBER, ToolKind.WRITE, ToolPolicy.AUTO)
            ).forEach { put(it.name, it) }
        }

    fun kind(name: String?): ToolKind? = all[name]?.kind

    fun defaultPolicy(name: String): ToolPolicy? = all[name]?.defaultPolicy

    /** The policy in [settings], or the tool's default. Unknown tools are [ToolPolicy.OFF]. */
    fun policy(settings: AppSettings, name: String): ToolPolicy {
        val info = all[name] ?: return ToolPolicy.OFF
        return settings.toolPolicies[name] ?: info.defaultPolicy
    }
}
