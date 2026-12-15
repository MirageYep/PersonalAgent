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

    fun ofCommand(command: String): Set<CommandRisk> = buildSet {
        if (deletes.any { it.containsMatchIn(command) }) add(CommandRisk.DELETES)
        if (installs.any { it.containsMatchIn(command) }) add(CommandRisk.INSTALLS)
        if (network.any { it.containsMatchIn(command) }) add(CommandRisk.NETWORK)
        if (looksSecret(command)) add(CommandRisk.SECRET)
    }

    fun ofContent(text: String): Set<CommandRisk> = if (looksSecret(text)) setOf(CommandRisk.SECRET) else emptySet()

    private fun looksSecret(text: String) = SensitiveContentFilter.isSensitive(text) || Redactor.redact(text) != text
}
