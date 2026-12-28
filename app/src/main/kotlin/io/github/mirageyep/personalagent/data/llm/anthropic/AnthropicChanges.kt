package io.github.mirageyep.personalagent.data.llm.anthropic

import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.domain.llm.ChatStart
import io.github.mirageyep.personalagent.domain.llm.SettingsChange
import io.github.mirageyep.personalagent.domain.llm.changes
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * A new level or persona in the middle of a chat, as a system message right after the question where it begins (PLAN
 * §9.6.7). Everything before it stays as it was sent, so the cache still holds it.
 */
internal object AnthropicChanges {
    /** Needed only for a level; a system message with text alone needs no header. */
    const val BETA = "mid-conversation-output-config-2026-07-01"

    /** The messages of [turns], with what is new after each question. Comes last, so no cache mark ever stands on it. */
    fun messages(
        turns: List<AnthropicCache.Turn>,
        start: ChatStart?,
        json: (AnthropicCache.Turn) -> JsonObject
    ): List<JsonObject> {
        if (start == null) return turns.map(json)
        val changes = start.changes(turns.map { it.settings })
        return turns.flatMapIndexed { i, turn -> listOfNotNull(json(turn), changes[i]?.let(::message)) }
    }

    fun saysLevel(body: JsonObject): Boolean =
        body.arr("messages").orEmpty().any { "output_config" in it.obj().orEmpty() }

    private fun message(change: SettingsChange) = buildJsonObject {
        put("role", "system")
        putJsonArray("content") {
            change.persona?.let { text ->
                add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", text)
                    }
                )
            }
        }
        change.level?.let { level -> putJsonObject("output_config") { put("effort", level.value) } }
    }
}
