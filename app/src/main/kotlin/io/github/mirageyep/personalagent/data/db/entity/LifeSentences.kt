package io.github.mirageyep.personalagent.data.db.entity

import io.github.mirageyep.personalagent.domain.memory.LifeSentence
import kotlinx.serialization.json.Json

/** [LifePageEntity.sentences] as JSON. */
object LifeSentences {
    fun encode(list: List<LifeSentence>): String = Json.encodeToString(list)

    fun decode(json: String): List<LifeSentence> = Json.decodeFromString(json)

    /** [json] without the sentences that cite a memory, or null when none does. */
    fun without(memoryId: String, json: String): String? {
        val all = decode(json)
        val rest = all.filter { memoryId !in it.ids }
        return if (rest.size == all.size) null else encode(rest)
    }
}
