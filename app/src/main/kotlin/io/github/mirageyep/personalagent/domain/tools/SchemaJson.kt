package io.github.mirageyep.personalagent.domain.tools

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One parameter of a tool schema. */
class SchemaParam(val name: String, val type: String, val description: String, val enum: List<String>? = null)

/**
 * Tool schemas with only type, enum, description, properties and required, which every supported API accepts. Inside a
 * parameter the keys come in that order; the output must never change for a tool, so requests stay byte-stable.
 */
object SchemaJson {
    fun string(name: String, description: String, enum: List<String>? = null) =
        SchemaParam(name, "string", description, enum)

    fun integer(name: String, description: String) = SchemaParam(name, "integer", description)

    fun boolean(name: String, description: String) = SchemaParam(name, "boolean", description)

    fun schema(vararg params: SchemaParam, required: List<String> = emptyList()): String = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            for (p in params) {
                putJsonObject(p.name) {
                    put("type", p.type)
                    p.enum?.let { values -> putJsonArray("enum") { values.forEach { add(JsonPrimitive(it)) } } }
                    put("description", p.description)
                }
            }
        }
        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }.toString()
}
