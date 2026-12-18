package io.github.mirageyep.personalagent.data.db

import androidx.room.TypeConverter
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort

/** Thinking levels are stored as the value sent to the API; names written by older versions ("HIGH") still read. */
class Converters {
    @TypeConverter
    fun effortToText(effort: ReasoningEffort?): String? = effort?.value

    @TypeConverter
    fun textToEffort(text: String?): ReasoningEffort? = text?.let(ReasoningEffort::of)
}
