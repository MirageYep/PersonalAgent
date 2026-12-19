package io.github.mirageyep.personalagent.domain.tools

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** A problem with the arguments, worded for the model. */
internal class BadArgs(message: String) : Exception(message)

/** Reads a tool call's JSON arguments; every problem is a [BadArgs] the model can act on. */
internal class ToolArgs private constructor(private val obj: JsonObject) {
    fun string(name: String): String? {
        val v = obj[name] ?: return null
        if (v is JsonNull) return null
        if (v !is JsonPrimitive || !v.isString) throw BadArgs("$name must be a string.")
        return v.content
    }

    fun requireString(name: String): String = string(name) ?: throw BadArgs("$name is required.")

    fun int(name: String): Int? {
        val v = obj[name] ?: return null
        if (v is JsonNull) return null
        val p = v as? JsonPrimitive ?: throw BadArgs("$name must be a whole number.")
        // Some models send numbers as strings or as 2.0.
        val n = p.longOrNull ?: p.doubleOrNull?.takeIf { it % 1.0 == 0.0 }?.toLong() ?: p.content.trim().toLongOrNull()
            ?: throw BadArgs("$name must be a whole number.")
        return n.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    fun bool(name: String): Boolean? {
        val v = obj[name] ?: return null
        if (v is JsonNull) return null
        val p = v as? JsonPrimitive ?: throw BadArgs("$name must be true or false.")
        return p.booleanOrNull ?: when (p.content.trim().lowercase()) {
            "true" -> true
            "false" -> false
            else -> throw BadArgs("$name must be true or false.")
        }
    }

    companion object {
        private val json = Json { isLenient = false }

        fun parse(text: String): ToolArgs {
            val trimmed = text.trim().ifEmpty { "{}" }
            val element =
                try {
                    json.parseToJsonElement(trimmed)
                } catch (e: SerializationException) {
                    throw BadArgs("the arguments are not valid JSON (they may have been cut off). Send them again.")
                }
            return ToolArgs(element as? JsonObject ?: throw BadArgs("the arguments must be a JSON object."))
        }
    }
}
