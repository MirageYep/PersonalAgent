package io.github.mirageyep.personalagent.domain.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Reads a list of objects from a model's answer, which may be wrapped in prose or code fences, or cut off. */
object JsonAnswer {
    private val json = Json { isLenient = true }
    private val flatObject = Regex("\\{[^{}]*\\}")

    /**
     * The objects in the list called [list]; each has a field [marker], which is how those of a cut-off answer are
     * known. Null when the answer holds no usable JSON at all.
     */
    fun objects(raw: String, list: String, marker: String): List<JsonObject>? =
        (whole(raw, list, marker) ?: pieces(raw, marker))?.filterIsInstance<JsonObject>()

    private fun whole(raw: String, list: String, marker: String): List<JsonElement>? {
        for ((open, close) in listOf('{' to '}', '[' to ']')) {
            val start = raw.indexOf(open)
            val end = raw.lastIndexOf(close)
            if (start < 0 || end < start) continue
            val root = runCatching { json.parseToJsonElement(raw.substring(start, end + 1)) }.getOrNull()
            if (root is JsonArray) return root
            if (root is JsonObject) return root[list] as? JsonArray ?: if (marker in root) listOf(root) else null
        }
        return null
    }

    /** The complete objects of an answer that was cut off in the middle. */
    private fun pieces(raw: String, marker: String): List<JsonElement>? = flatObject.findAll(raw)
        .mapNotNull { runCatching { json.parseToJsonElement(it.value) }.getOrNull() }
        .filter { it is JsonObject && marker in it }
        .toList()
        .ifEmpty { null }
}

internal fun JsonObject.text(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.texts(name: String): List<String> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.orEmpty()

/** Checks what can be checked in a text that a model wrote from other texts. */
object Faithful {
    private val NUMBER = Regex("\\p{Nd}+")
    private val ADDRESS =
        Regex("://|\\bwww\\.|\\b[\\w-]+\\.(com|org|net|io|dev|app|info|co|cn|de)\\b", RegexOption.IGNORE_CASE)

    /** No number in [text] that [source] does not have. */
    fun hasNumbersOf(source: String, text: String): Boolean = numbers(source).containsAll(numbers(text))

    fun hasAddress(text: String): Boolean = ADDRESS.find(text) != null

    private fun numbers(s: String) = NUMBER.findAll(s).map { it.value.trimStart('0') }.toSet()
}
