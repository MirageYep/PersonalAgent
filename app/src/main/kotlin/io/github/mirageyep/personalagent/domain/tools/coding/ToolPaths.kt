package io.github.mirageyep.personalagent.domain.tools.coding

import io.github.mirageyep.personalagent.domain.tools.BadArgs

/** Paths as the model writes them: relative to the project, or "~/…" or absolute inside the workspace. */
internal object ToolPaths {
    private const val MAX_CHARS = 4_096

    fun check(path: String, name: String = "path"): String {
        if (path.isBlank()) throw BadArgs("$name is empty.")
        if (path.length > MAX_CHARS) throw BadArgs("$name is too long.")
        if (path.any { it == '\u0000' || it == '\n' || it == '\r' }) throw BadArgs("$name contains a line break.")
        return path.trim()
    }

    /** For the user: "~/cupcake/demo/src/main.py". */
    fun display(projectFolder: String, path: String): String {
        val p = path.trim()
        if (p.startsWith("/") || p.startsWith("~")) return p
        val rel = p.removePrefix("./").trimEnd('/')
        return if (rel.isEmpty() || rel == ".") projectFolder else "${projectFolder.trimEnd('/')}/$rel"
    }
}
