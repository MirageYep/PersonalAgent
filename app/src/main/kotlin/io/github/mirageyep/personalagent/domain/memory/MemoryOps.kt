package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import kotlinx.serialization.json.JsonObject

/** One change to long-term memory, as proposed by the model. Ids are the short ones from the prompt. */
sealed interface MemoryOp {
    data class Add(
        val type: MemoryType,
        val content: String,
        val importance: Int,
        val evidence: String? = null,
        val sensitive: Boolean = false
    ) : MemoryOp

    data class Update(val id: String, val content: String, val evidence: String? = null) : MemoryOp

    data class Delete(val id: String) : MemoryOp
}

/** Reads the model's answer, which may be wrapped in prose or code fences, partly wrong, or cut off. */
object MemoryOpsParser {
    const val MAX_OPS = 10

    /** Null when the answer holds no usable JSON at all. Invalid operations are skipped. */
    fun parse(raw: String): List<MemoryOp>? {
        val operations = JsonAnswer.objects(raw, "operations", "op") ?: return null
        return operations.mapNotNull(::operation).take(MAX_OPS)
    }

    private fun operation(o: JsonObject): MemoryOp? {
        fun text(name: String) = o.text(name)
        return when (text("op")?.uppercase()) {
            "ADD" ->
                MemoryOp.Add(
                    type = MemoryType.entries.firstOrNull { it.name == text("type")?.uppercase() } ?: MemoryType.FACT,
                    content = text("content") ?: return null,
                    importance = (text("importance")?.toDoubleOrNull()?.toInt() ?: DEFAULT_IMPORTANCE).coerceIn(1, 5),
                    evidence = text("evidence"),
                    sensitive = text("sensitive").toBoolean()
                )

            "UPDATE" -> MemoryOp.Update(text("id") ?: return null, text("content") ?: return null, text("evidence"))

            "DELETE" -> MemoryOp.Delete(text("id") ?: return null)

            else -> null
        }
    }

    private const val DEFAULT_IMPORTANCE = 3
}

/** An archived memory that another one replaced. It can be true again, so it does not count as known. */
fun gaveWay(m: Memory): Boolean = m.status == MemoryStatus.ARCHIVED && m.supersededById != null

/** Changes only after a review: pinned ones, rules, and what the user wrote or edited (PLAN §9.5.4). */
val Memory.isProtected: Boolean
    get() = pinned || type == MemoryType.INSTRUCTION || source == MemorySource.USER

/** Follows what replaced the memory [id] to the one that counts now. */
fun current(id: String, all: Map<String, Memory>): Memory? {
    var m = all[id]
    val seen = HashSet<String>()
    while (m != null && gaveWay(m) && seen.add(m.id)) m = all[m.supersededById]
    return m
}

/** Whether [now] is still what was read as [before]. How often it was used does not matter. */
internal fun unchanged(now: Memory, before: Memory?): Boolean = now.status == MemoryStatus.ACTIVE &&
    now.supersededById == null && before?.copy(useCount = now.useCount, lastUsedAt = now.lastUsedAt) == now

object MemoryText {
    /** One line of at most [Memory.MAX_LENGTH] characters. */
    fun clean(raw: String): String {
        val line = raw.replace(Regex("\\s+"), " ").trim()
        if (line.length <= Memory.MAX_LENGTH) return line
        val cut = line.take(Memory.MAX_LENGTH - 1)
        val space = cut.lastIndexOf(' ')
        val end = if (space > Memory.MAX_LENGTH / 2) space else cut.length - if (cut.last().isHighSurrogate()) 1 else 0
        return cut.take(end).trimEnd() + "…"
    }

    /** Equal for statements that differ only in case, spacing or punctuation. */
    fun key(content: String): String = content.lowercase().filter { it.isLetterOrDigit() }
}
