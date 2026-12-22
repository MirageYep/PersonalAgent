package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.github.mirageyep.personalagent.domain.memory.SensitiveContentFilter

/** Labels for approval cards. They help the user read a command; approval, not this, is the protection. */
object CommandRisks {
    /** Where a command starts: the beginning, after ; & | ( ` or $(, optionally behind sudo, xargs, env or time. */
    private const val AT_COMMAND = "(^|[;&|(`]|\\$\\()\\s*((sudo|xargs|env|time|nohup)\\s+(-\\S+\\s+)*)?"

    private val deletes =
        listOf(
            Regex("$AT_COMMAND(rm|rmdir|shred|unlink|truncate)(\\s|$)"),
            Regex("\\bgit\\s+(clean|reset\\s+--hard|checkout\\s+--\\s|restore\\b)"),
            Regex("\\bfind\\b.*\\s-delete\\b"),
            // An overwriting redirect: not 2>, &>, >> or >&.
            Regex("(^|[^0-9>&])>(?![>&])\\s*[^\\s>&|]")
        )
    private val installs =
        listOf(
            Regex("\\b(pkg|apt|apt-get)\\s+(install|add|upgrade|reinstall|remove|uninstall|purge)\\b"),
            Regex("\\bpip3?\\s+install\\b"),
            Regex("\\bnpm\\s+(i|install|ci|add)\\b"),
            Regex("\\b(yarn|pnpm)\\s+(add|install)\\b"),
            Regex("\\b(cargo|gem|go)\\s+install\\b")
        )
    private val network =
        listOf(
            Regex("$AT_COMMAND(curl|wget|ssh|scp|sftp|rsync|nc|ncat|telnet|ftp)(\\s|$)"),
            Regex("\\bgit\\s+(clone|pull|push|fetch)\\b")
        )

    /**
     * Programs that read web pages, where a command can start: also in `sh -c "…"`, in a loop or a condition, and behind
     * options, a time limit or variables. The group is what follows, up to the next command.
     */
    private val pageReaders =
        Regex(
            "(?:^|[;&|(`\\{!\\n]|\\s-\\w*c\\s+[\"']|\\b(?:then|do|else|if|while|until)\\s)\\s*" +
                "(?:(?:sudo|xargs|env|time|nohup|exec|timeout)\\s+|" +
                "-\\S+\\s+|\\{\\}\\s+|\\d\\S*\\s+|\\w+=\\S*\\s+){0,8}" +
                "(?:[\\w.~/-]*/)?(?:curl|wget|lynx|w3m|links|elinks|https?|xh)(?=\\s|$)((?:(?!&&)[^;|\\n])*)"
        )
    private val server = Regex("\\b(?:https?|ftp)://([^\\s/\"'`?#;|&)]+)", RegexOption.IGNORE_CASE)
    private val thisPhone =
        Regex("(?:localhost|127\\.\\d+\\.\\d+\\.\\d+|0\\.0\\.0\\.0|\\[::1\\])(?::.*)?", RegexOption.IGNORE_CASE)
    private val nameWithDot = Regex("(?:^|[\\s\"'])[\\w-]+(?:\\.[\\w-]+)+")

    /**
     * The command brings text from the web into the chat or a file, as `web_fetch` does (DEC-023). A server on this
     * phone, such as a web app being tried out, is not the web. Scripts that fetch by themselves are not recognized.
     */
    fun readsWeb(command: String): Boolean = pageReaders.findAll(command).any { reader ->
        val args = reader.groupValues[1]
        // The address may be in a variable or come from another command.
        val elsewhere = '$' in args || "xargs" in reader.value
        val servers = serversIn(args).ifEmpty { if (elsewhere) serversIn(command) else emptyList() }
        when {
            servers.isNotEmpty() -> servers.any { !thisPhone.matches(it) }
            thisPhone.containsMatchIn(args) -> false
            else -> elsewhere || nameWithDot.containsMatchIn(args)
        }
    }

    private fun serversIn(text: String): List<String> = server.findAll(text).map { it.groupValues[1] }.toList()

    fun ofCommand(command: String): Set<CommandRisk> = buildSet {
        if (deletes.any { it.containsMatchIn(command) }) add(CommandRisk.DELETES)
        if (installs.any { it.containsMatchIn(command) }) add(CommandRisk.INSTALLS)
        if (network.any { it.containsMatchIn(command) }) add(CommandRisk.NETWORK)
        if (looksSecret(command)) add(CommandRisk.SECRET)
    }

    fun ofContent(text: String): Set<CommandRisk> = if (looksSecret(text)) setOf(CommandRisk.SECRET) else emptySet()

    private fun looksSecret(text: String) = SensitiveContentFilter.isSensitive(text) || Redactor.redact(text) != text
}
