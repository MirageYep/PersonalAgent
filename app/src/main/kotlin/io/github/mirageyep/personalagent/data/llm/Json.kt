package io.github.mirageyep.personalagent.data.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Tolerant JSON access for provider payloads: wrong types read as null instead of throwing. */
internal val LlmJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject

internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf {
    it !is JsonNull &&
        it.isString
}?.content

/** Accepts numbers and numeric strings (OpenRouter sends prices as strings). */
internal fun JsonObject.num(key: String): Double? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }

internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf {
    it !is JsonNull
}?.longOrNull?.toInt()

internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf {
    it !is JsonNull
}?.booleanOrNull

/** `{"supported": true}` leaf of the Anthropic capabilities tree. */
internal fun JsonObject.supported(vararg path: String): Boolean? {
    var node: JsonObject = this
    for (key in path) node = node.obj(key) ?: return null
    return node.bool("supported")
}

internal fun parseJsonOrNull(text: String): JsonElement? = runCatching { LlmJson.parseToJsonElement(text) }.getOrNull()

/** Top-level keys of [extra] override [base] (the provider's "extra body" escape hatch). */
internal fun JsonObject.mergedWith(extra: JsonObject?): JsonObject = if (extra == null ||
    extra.isEmpty()
) {
    this
} else {
    JsonObject(this + extra)
}
