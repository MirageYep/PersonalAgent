package io.github.mirageyep.personalagent.domain.tools

/** One line of a diff. */
data class DiffLine(val kind: Kind, val text: String) {
    enum class Kind { CONTEXT, ADDED, REMOVED }
}

/** Lines are numbered from 1. */
data class DiffHunk(
    val oldStart: Int,
    val oldCount: Int,
    val newStart: Int,
    val newCount: Int,
    val lines: List<DiffLine>
)

data class DiffResult(
    val hunks: List<DiffHunk>,
    val added: Int,
    val removed: Int,
    val oldLines: Int,
    val newLines: Int,
    /** Too large to show line by line: only the counts are known. */
    val summaryOnly: Boolean = false,
    /** Some lines were left out of [hunks] to keep the card short. */
    val truncated: Boolean = false,
    /** The file uses Windows line endings; "\r" is not shown. */
    val crlf: Boolean = false
) {
    val unchanged: Boolean get() = added == 0 && removed == 0
}

/** Line diff for approval cards: unified hunks with 3 lines of context. */
object LineDiff {
    private const val CONTEXT = 3
    const val MAX_TOTAL_LINES = 20_000
    const val MAX_SHOWN_LINES = 400

    /** Above this many cells the changed middle is shown as removed, then added. */
    private const val MAX_TABLE = 2_000_000L

    fun diff(old: String, new: String): DiffResult {
        val crlf = "\r\n" in old || "\r\n" in new
        val a = lines(old)
        val b = lines(new)
        if (a.size + b.size > MAX_TOTAL_LINES) {
            // Counts without line matching; enough for a summary.
            val common = a.toSet().intersect(b.toSet())
            return DiffResult(
                emptyList(),
                b.count { it !in common },
                a.count { it !in common },
                a.size,
                b.size,
                summaryOnly = true,
                crlf = crlf
            )
        }
        val script = script(a, b)
        val added = script.count { it.kind == DiffLine.Kind.ADDED }
        val removed = script.count { it.kind == DiffLine.Kind.REMOVED }
        val (hunks, truncated) = hunks(script)
        return DiffResult(hunks, added, removed, a.size, b.size, truncated = truncated, crlf = crlf)
    }

    /** Lines without their end; a final line break does not make an extra empty line. */
    fun lines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val parts = text.split('\n').map { it.removeSuffix("\r") }
        return if (text.endsWith('\n')) parts.dropLast(1) else parts
    }

    private fun script(a: List<String>, b: List<String>): List<DiffLine> {
        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) start++
        var endA = a.size
        var endB = b.size
        while (endA > start && endB > start && a[endA - 1] == b[endB - 1]) {
            endA--
            endB--
        }
        val out = ArrayList<DiffLine>(a.size + b.size)
        for (i in 0 until start) out += DiffLine(DiffLine.Kind.CONTEXT, a[i])
        val midA = a.subList(start, endA)
        val midB = b.subList(start, endB)
        if (midA.size.toLong() * midB.size <= MAX_TABLE) {
            out += lcs(midA, midB)
        } else {
            midA.forEach { out += DiffLine(DiffLine.Kind.REMOVED, it) }
            midB.forEach { out += DiffLine(DiffLine.Kind.ADDED, it) }
        }
        for (i in endA until a.size) out += DiffLine(DiffLine.Kind.CONTEXT, a[i])
        return out
    }

    /** Longest common subsequence by table; removals come before additions in each changed run. */
    private fun lcs(a: List<String>, b: List<String>): List<DiffLine> {
        val n = a.size
        val m = b.size
        val table = IntArray((n + 1) * (m + 1))
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                table[i * (m + 1) + j] =
                    if (a[i] == b[j]) {
                        table[(i + 1) * (m + 1) + j + 1] + 1
                    } else {
                        maxOf(table[(i + 1) * (m + 1) + j], table[i * (m + 1) + j + 1])
                    }
            }
        }
        val out = ArrayList<DiffLine>(n + m)
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    out += DiffLine(DiffLine.Kind.CONTEXT, a[i])
                    i++
                    j++
                }

                table[(i + 1) * (m + 1) + j] >= table[i * (m + 1) + j + 1] ->
                    out +=
                        DiffLine(DiffLine.Kind.REMOVED, a[i++])

                else -> out += DiffLine(DiffLine.Kind.ADDED, b[j++])
            }
        }
        while (i < n) out += DiffLine(DiffLine.Kind.REMOVED, a[i++])
        while (j < m) out += DiffLine(DiffLine.Kind.ADDED, b[j++])
        return out
    }

    private fun hunks(script: List<DiffLine>): Pair<List<DiffHunk>, Boolean> {
        val changed = script.indices.filter { script[it].kind != DiffLine.Kind.CONTEXT }
        if (changed.isEmpty()) return emptyList<DiffHunk>() to false
        // Ranges of the script to show, merged when their context touches.
        val ranges = ArrayList<IntRange>()
        for (i in changed) {
            val from = maxOf(0, i - CONTEXT)
            val to = minOf(script.lastIndex, i + CONTEXT)
            val last = ranges.lastOrNull()
            if (last != null && from <= last.last + 1) ranges[ranges.lastIndex] = last.first..to else ranges += from..to
        }
        // Line numbers before each script position.
        val oldAt = IntArray(script.size + 1)
        val newAt = IntArray(script.size + 1)
        for ((i, line) in script.withIndex()) {
            oldAt[i + 1] = oldAt[i] + if (line.kind != DiffLine.Kind.ADDED) 1 else 0
            newAt[i + 1] = newAt[i] + if (line.kind != DiffLine.Kind.REMOVED) 1 else 0
        }
        var shown = 0
        var truncated = false
        val hunks = ArrayList<DiffHunk>()
        for (range in ranges) {
            if (shown >= MAX_SHOWN_LINES) {
                truncated = true
                break
            }
            val take = minOf(range.last - range.first + 1, MAX_SHOWN_LINES - shown)
            if (take < range.last - range.first + 1) truncated = true
            val end = range.first + take
            val lines = script.subList(range.first, end)
            shown += lines.size
            hunks +=
                DiffHunk(
                    oldStart = oldAt[range.first] + 1,
                    oldCount = oldAt[end] - oldAt[range.first],
                    newStart = newAt[range.first] + 1,
                    newCount = newAt[end] - newAt[range.first],
                    lines = lines
                )
        }
        return hunks to truncated
    }
}
