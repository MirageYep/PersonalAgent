package io.github.mirageyep.personalagent.domain.tools.coding

import java.util.Locale

/** The texts the model gets back (PLAN §9.2.3). Kept in one place so they stay the same across releases. */
internal object ResultFormat {
    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun seconds(ms: Long): String = String.format(Locale.ROOT, "%.1f s", ms / 1000.0)

    fun lines(n: Int) = if (n == 1) "1 line" else "$n lines"

    /** `find` lines "path\ttype\tsize" → "src/", "main.py  1.2 KB". */
    fun listing(shownPath: String, raw: String, count: Int, max: Int): String {
        val entries = raw.split('\n').filter { it.isNotEmpty() }.map { line ->
            val fields = line.split('\t')
            val name = fields.getOrElse(0) { line }
            when (fields.getOrNull(1)) {
                "d" -> "$name/"
                "l" -> "$name@"
                "f" -> "$name  ${size(fields.getOrNull(2)?.toLongOrNull() ?: 0)}"
                else -> name
            }
        }
        val shown = if (shownPath.isEmpty() || shownPath == ".") "./" else shownPath.trimEnd('/') + "/"
        val total = if (count > max) "more than $max" else count.toString()
        return buildString {
            append("$shown ($total ${if (count == 1) "entry" else "entries"})")
            entries.forEach { append('\n').append(it) }
            if (count > max) append("\n[More than $max entries; list a subfolder or use glob.]")
            if (entries.isEmpty()) append("\n(empty)")
        }
    }

    /** grep lines "./a.py:12:text" → "a.py:12: text". */
    fun matches(raw: String, count: Int, max: Int, pattern: String): String {
        val lines = raw.split('\n').filter { it.isNotEmpty() }
        if (lines.isEmpty()) return "No matches for \"$pattern\"."
        val hit = Regex("^(.*?):(\\d+):(.*)$")
        return buildString {
            lines.forEachIndexed { i, line ->
                if (i > 0) append('\n')
                val m = hit.find(line)
                if (m == null) {
                    append(line)
                } else {
                    append(m.groupValues[1].removePrefix("./")).append(':').append(m.groupValues[2]).append(": ")
                        .append(m.groupValues[3])
                }
            }
            if (count > max) append("\n[$max matches shown; narrow the search to see more.]")
        }
    }
}
