package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
    private val json = Json { isLenient = true }
    private val flatObject = Regex("\\{[^{}]*\\}")

    /** Null when the answer holds no usable JSON at all. Invalid operations are skipped. */
    fun parse(raw: String): List<MemoryOp>? {
        val operations = whole(raw) ?: pieces(raw) ?: return null
        return operations.mapNotNull { (it as? JsonObject)?.let(::operation) }.take(MAX_OPS)
    }

    private fun whole(raw: String): List<JsonElement>? {
        for ((open, close) in listOf('{' to '}', '[' to ']')) {
            val start = raw.indexOf(open)
            val end = raw.lastIndexOf(close)
            if (start < 0 || end < start) continue
            val root = runCatching { json.parseToJsonElement(raw.substring(start, end + 1)) }.getOrNull()
            if (root is JsonArray) return root
            if (root is JsonObject) return root["operations"] as? JsonArray ?: if ("op" in root) listOf(root) else null
        }
        return null
    }

    /** The complete operations of an answer that was cut off in the middle. */
    private fun pieces(raw: String): List<JsonElement>? = flatObject.findAll(raw)
        .mapNotNull { runCatching { json.parseToJsonElement(it.value) }.getOrNull() }
        .filter { it is JsonObject && "op" in it }
        .toList()
        .ifEmpty { null }

    private fun operation(o: JsonObject): MemoryOp? {
        fun text(name: String) = (o[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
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
