package io.github.mirageyep.personalagent.domain.backup

import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonArray

/**
 * Calls in a backup. Versions 1.8.0 to 1.10.0 call a file damaged when it has a purpose they do not know, so a newer one
 * is written as CHAT, with its real name in `kind`. A purpose of a later version than this one is read as CHAT.
 */
internal object BackupUsage : JsonTransformingSerializer<List<UsageEvent>>(ListSerializer(UsageEvent.serializer())) {
    private const val PURPOSE = "purpose"
    private const val KIND = "kind"
    private val CHAT = JsonPrimitive(UsagePurpose.CHAT.name)

    /** What 1.8.0 knows. Never add to it. */
    private val old = setOf("CHAT", "TITLE", "MEMORY", "TEST", "SUMMARY")
    private val known = UsagePurpose.entries.mapTo(HashSet()) { it.name }

    override fun transformSerialize(element: JsonElement) = element.eachCall { call ->
        val purpose = call.getValue(PURPOSE)
        if ((purpose as JsonPrimitive).content in old) call else call + mapOf(PURPOSE to CHAT, KIND to purpose)
    }

    override fun transformDeserialize(element: JsonElement) = element.eachCall { call ->
        val name = listOf(KIND, PURPOSE).firstNotNullOfOrNull { (call[it] as? JsonPrimitive)?.content }
        call + (PURPOSE to if (name in known) JsonPrimitive(name) else CHAT)
    }

    private fun JsonElement.eachCall(change: (JsonObject) -> Map<String, JsonElement>) =
        JsonArray(jsonArray.map { if (it is JsonObject) JsonObject(change(it)) else it })
}
