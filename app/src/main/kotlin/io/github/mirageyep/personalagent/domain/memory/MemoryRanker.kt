package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryType
import kotlin.math.exp

/** Splits text into comparable words; Chinese, Japanese and Korean become overlapping character pairs. */
object MemoryTokenizer {
    private val stopwords: Set<String> =
        listOf(
            "a an and are as at be been but by can could did do does for from had has have",
            "how i if in into is it its just like me my no not of on or our please she he so",
            "some tell than that the their them then there these they this to too up us user",
            "users was we were what when where which who why will with would you your about"
        ).flatMap { it.split(' ') }.toSet()

    fun tokens(text: String): Set<String> {
        val out = LinkedHashSet<String>()
        val word = StringBuilder()
        val cjk = StringBuilder()

        fun flush() {
            if (word.isNotEmpty()) {
                val w = word.toString()
                // "runs" and "run" should match; "bus" and "is" should stay as they are.
                val base = if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w
                if (w !in stopwords && (base.length > 1 || base[0].isDigit())) out += base
                word.clear()
            }
            if (cjk.length == 1) out += cjk.toString()
            for (i in 0 until cjk.length - 1) out += cjk.substring(i, i + 2)
            cjk.clear()
        }
        for (c in text.lowercase()) {
            when {
                ContextWindowPlanner.isCjk(c) && c.isLetterOrDigit() -> {
                    if (word.isNotEmpty()) flush()
                    cjk.append(c)
                }

                c.isLetterOrDigit() -> {
                    if (cjk.isNotEmpty()) flush()
                    word.append(c)
                }

                c == '\'' || c == '’' -> Unit

                else -> flush()
            }
        }
        flush()
        return out
    }
}

/** Picks the memories worth sending (PLAN §2.4). Pure and deterministic: ties break by id. */
object MemoryRanker {
    private const val DAY_MS = 86_400_000.0

    /** Pinned items and instructions are always included, up to this cost. */
    private const val ALWAYS_MAX_TOKENS = 3_000

    /** Memories are included whatever the question is. */
    fun isAlways(m: Memory) = m.pinned || m.type == MemoryType.INSTRUCTION

    /** [meaning]: how close each memory is to the question, 0–1 by id (`MemoryVectors`). */
    fun score(m: Memory, query: Set<String>, now: Long, meaning: Map<String, Double> = emptyMap()): Double {
        val ageDays = ((now - m.updatedAt) / DAY_MS).coerceAtLeast(0.0)
        return (if (m.pinned) 2.0 else 0.0) +
            0.6 * m.importance / 5 +
            0.8 * maxOf(overlap(m, query), meaning[m.id] ?: 0.0) +
            0.4 * exp(-ageDays / 30) +
            0.2 * m.useCount.coerceAtMost(10) / 10
    }

    /** Share of matching words, 0–1. */
    fun overlap(m: Memory, query: Set<String>): Double {
        val words = MemoryTokenizer.tokens(m.content)
        if (words.isEmpty() || query.isEmpty()) return 0.0
        return words.count { it in query }.toDouble() / minOf(words.size, query.size)
    }

    fun ranked(
        memories: List<Memory>,
        query: String,
        now: Long,
        meaning: Map<String, Double> = emptyMap()
    ): List<Memory> {
        val words = MemoryTokenizer.tokens(query)
        return memories.map { it to score(it, words, now, meaning) }
            .sortedWith(compareByDescending<Pair<Memory, Double>> { it.second }.thenBy { it.first.id })
            .map { it.first }
    }

    /**
     * Always-included memories first, then the best others while they fit into [budgetTokens]. With [onlyRelevant],
     * others need at least one word in common with [query].
     */
    fun select(
        memories: List<Memory>,
        query: String,
        now: Long,
        budgetTokens: Int,
        onlyRelevant: Boolean = false,
        meaning: Map<String, Double> = emptyMap()
    ): List<Memory> {
        val words = MemoryTokenizer.tokens(query)
        val (always, others) = ranked(memories, query, now, meaning).partition(::isAlways)
        var spent = 0
        val out = ArrayList<Memory>()

        fun take(m: Memory, limit: Int) {
            val cost = tokens(m)
            if (spent + cost > limit) return
            spent += cost
            out += m
        }
        always.forEach { take(it, ALWAYS_MAX_TOKENS) }
        others.filter { !onlyRelevant || overlap(it, words) > 0 }.forEach { take(it, budgetTokens) }
        return out
    }

    fun tokens(m: Memory): Int = ContextWindowPlanner.estimateText(m.content) + 8
}
