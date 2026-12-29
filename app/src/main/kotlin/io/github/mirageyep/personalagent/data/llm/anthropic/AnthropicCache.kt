package io.github.mirageyep.personalagent.data.llm.anthropic

import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Where prompt cache marks go in an Anthropic request (PLAN §9.4.5). At most three: the system prompt (or the last tool
 * without one), the previous question, and the last user turn. Marks go only on user turns' last blocks, never on
 * assistant blocks, so replayed blocks go back exactly as received. Tool results get a 5-minute mark, which also keeps
 * every one-hour mark ahead of the 5-minute ones.
 */
internal object AnthropicCache {
    /** A role ("user" or "assistant") and its content blocks. [settings]: of a question whose answer changes some. */
    data class Turn(val role: String, val blocks: List<JsonObject>, val settings: TurnSettings? = null)

    fun control(lifetime: CacheLifetime): JsonObject = buildJsonObject {
        put("type", "ephemeral")
        if (lifetime == CacheLifetime.ONE_HOUR) put("ttl", "1h")
    }

    /** The system prompt as a one-block array carrying M1. */
    fun system(text: String, spec: PromptCacheSpec): JsonArray = JsonArray(
        listOf(
            buildJsonObject {
                put("type", "text")
                put("text", text)
                put("cache_control", control(spec.lifetime))
            }
        )
    )

    /** M1 on the last tool, for a request without a system prompt. */
    fun lastTool(tools: List<JsonObject>, spec: PromptCacheSpec): List<JsonObject> =
        if (tools.isEmpty()) tools else tools.dropLast(1) + tools.last().marked(control(spec.lifetime))

    /** M2 on the previous question's last block, M3 on the last user turn's last block. */
    fun mark(turns: List<Turn>, spec: PromptCacheSpec): List<Turn> {
        val tail = turns.indexOfLast { it.role == USER }
        if (tail < 0) return turns
        val previous = (tail - 1 downTo 0).firstOrNull { turns[it].isQuestion() }
        val long = control(spec.lifetime)
        val result = turns.toMutableList()
        if (previous != null) result[previous] = turns[previous].markLast(long)
        val tailMark = if (turns[tail].isQuestion()) long else control(CacheLifetime.FIVE_MINUTES)
        result[tail] = turns[tail].markLast(tailMark)
        return result
    }

    /** A user turn with something besides tool results: what the user asked. */
    private fun Turn.isQuestion() =
        role == USER && blocks.any { (it["type"] as? JsonPrimitive)?.content != TOOL_RESULT }

    private fun Turn.markLast(control: JsonObject) =
        if (blocks.isEmpty()) this else copy(blocks = blocks.dropLast(1) + blocks.last().marked(control))

    private fun JsonObject.marked(control: JsonObject) = JsonObject(this + ("cache_control" to control))

    private const val USER = "user"
    private const val TOOL_RESULT = "tool_result"
}
