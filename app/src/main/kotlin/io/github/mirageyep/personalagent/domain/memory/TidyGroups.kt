package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.domain.model.Memory

/** The [memories] of one call, oldest first, and [until] where everything was looked at after it. */
data class TidyCall(val memories: List<Memory>, val until: Long)

/** Decides which memories the helper model compares with each other (PLAN §9.5.4). Pure. */
object TidyGroups {
    private const val MAX_SIMILAR = 5
    private const val MAX_NEAR = 3

    /**
     * The next call for what changed after [since], or null when nothing did. All memories go out together when they
     * fit into [perCall]: two that contradict each other may share no word. Otherwise the changed ones do, oldest
     * first, each with those that look similar. [vectors] by memory id are normalized; without them, words decide.
     */
    fun next(
        eligible: List<Memory>,
        since: Long?,
        perCall: Int,
        vectors: Map<String, FloatArray> = emptyMap()
    ): TidyCall? {
        val changed = eligible.filter { since == null || it.updatedAt > since }.sortedWith(OLDEST)
        if (changed.isEmpty() || eligible.size < 2) return null
        if (eligible.size <= perCall) return TidyCall(eligible.sortedWith(OLDEST), changed.last().updatedAt)

        val similar = Similar(eligible, vectors)
        val chosen = LinkedHashMap<String, Memory>()
        var done = 0
        for (m in changed) {
            val group = (listOf(m) + similar.to(m)).filter { it.id !in chosen }
            if (chosen.size + group.size > perCall && chosen.isNotEmpty()) break
            group.take(perCall).forEach { chosen[it.id] = it }
            done++
        }
        // Several can have the same time: rather look at some of them twice than at one never.
        val last = changed[done - 1].updatedAt
        val until = if (changed.getOrNull(done)?.updatedAt == last) last - 1 else last
        return TidyCall(chosen.values.sortedWith(OLDEST), until)
    }

    private val OLDEST = compareBy<Memory> { it.updatedAt }.thenBy { it.id }

    private class Similar(private val all: List<Memory>, private val vectors: Map<String, FloatArray>) {
        private val words: Map<String, Set<String>>

        init {
            val tokens = all.associate { it.id to MemoryTokenizer.tokens(it.content) }
            val count = HashMap<String, Int>()
            tokens.values.forEach { set -> set.forEach { count.merge(it, 1, Int::plus) } }
            // A word that every tenth memory has says nothing about two of them.
            words = tokens.mapValues { (_, set) -> set.filterTo(HashSet()) { count.getValue(it) * 10 <= all.size } }
        }

        fun to(m: Memory): List<Memory> {
            val own = words.getValue(m.id)
            val byWords =
                all.mapNotNull { other ->
                    val theirs = words.getValue(other.id)
                    val shorter = minOf(own.size, theirs.size)
                    val both = own.count { it in theirs }
                    if (other.id == m.id || shorter == 0 || both * 2 < shorter) {
                        null
                    } else {
                        other to both.toDouble() / shorter
                    }
                }.sortedWith(BEST).take(MAX_SIMILAR)
            val vector = vectors[m.id]
            val byMeaning =
                if (vector == null) {
                    emptyList()
                } else {
                    all.mapNotNull { other ->
                        vectors[other.id]?.takeIf { other.id != m.id && it.size == vector.size }
                            ?.let { other to cosine(vector, it) }
                    }.sortedWith(BEST).take(MAX_NEAR)
                }
            return (byWords + byMeaning).map { it.first }.distinctBy { it.id }
        }
    }

    private val BEST = compareByDescending<Pair<Memory, Double>> { it.second }.thenBy { it.first.id }
}

/** Of two normalized vectors. */
internal fun cosine(a: FloatArray, b: FloatArray): Double {
    var sum = 0.0
    for (i in a.indices) sum += a[i] * b[i]
    return sum
}
