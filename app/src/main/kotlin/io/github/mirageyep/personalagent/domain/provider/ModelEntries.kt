package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a provider's form says about one of its models: who it is and how hard it can think. */
data class ModelEntry(
    /** As the provider names it. */
    val id: String,
    /** Blank for the name that is known for this ID, or the ID itself. */
    val name: String = "",
    /** In the user's order, exactly as they are sent. */
    val levels: List<ReasoningEffort> = emptyList(),
    /** One of [levels], or null: then the provider decides. */
    val default: ReasoningEffort? = null
) {
    /** [model] with what is written here, ready to be used. Everything else about it stays. */
    fun applyTo(model: ModelConfig): ModelConfig {
        val now = of(model)
        val named = model.copy(displayName = name.ifBlank { model.displayName }, enabled = true)
        // Levels that are kept while Reasoning is off do not show here, so they must not get lost here either.
        if (levels == now.levels && default == now.default) return named
        return named.withThinking(levels.isNotEmpty() || model.capabilities.reasoning, levels, default)
    }

    companion object {
        fun of(model: ModelConfig): ModelEntry {
            val levels = model.capabilities.offeredEfforts
            return ModelEntry(
                model.modelId,
                ownName(model.displayName, model.modelId),
                levels,
                model.defaults.reasoningEffort?.takeIf { it in levels }
            )
        }

        fun of(info: ModelInfo) =
            ModelEntry(info.modelId, ownName(info.displayName, info.modelId), info.capabilities.offeredEfforts)

        /** A name that only repeats the [id] would stay behind when the ID is changed in the code. */
        private fun ownName(name: String, id: String) = name.takeIf { it != id }.orEmpty()
    }
}

/** Why [ModelsCode] cannot be read. [about] says where to look: the line, the field, the model or the level. */
data class CodeProblem(val kind: Kind, val about: String = "") {
    enum class Kind {
        /** [about] is the number of the line, if it is known. */
        NOT_JSON,

        /** Not a list of models in braces. */
        NOT_A_LIST,
        UNKNOWN_FIELD,

        /** [about] is the number of the model, from 1. */
        NO_ID,
        SAME_ID,

        /** Not a list of levels. [about] is the model. */
        NOT_LEVELS,
        BAD_LEVEL,
        DEFAULT_NOT_LISTED
    }
}

/**
 * The models of a provider as text, for whoever would rather write or paste them than tap:
 *
 * ```
 * [
 *   {
 *     "id": "claude-opus-5-6",
 *     "name": "Claude Opus 5.6",
 *     "thinkingLevels": ["low", "high", "max"],
 *     "defaultLevel": "high"
 *   }
 * ]
 * ```
 *
 * Only the ID is needed. Reading is strict, so that a mistyped field is never silently ignored.
 */
object ModelsCode {
    private const val ID = "id"
    private const val NAME = "name"
    private const val LEVELS = "thinkingLevels"
    private const val DEFAULT = "defaultLevel"

    sealed interface Result {
        data class Ok(val models: List<ModelEntry>) : Result

        data class Failed(val problem: CodeProblem) : Result
    }

    private class Unreadable(val problem: CodeProblem) : Exception()

    fun write(models: List<ModelEntry>): String {
        if (models.isEmpty()) return ""
        return models.joinToString(",\n", "[\n", "\n]") { m ->
            listOfNotNull(
                field(ID, quoted(m.id)),
                m.name.takeIf { it.isNotBlank() }?.let { field(NAME, quoted(it)) },
                field(LEVELS, m.levels.joinToString(", ", "[", "]") { quoted(it.value) }),
                m.default?.let { field(DEFAULT, quoted(it.value)) }
            ).joinToString(",\n    ", "  {\n    ", "\n  }")
        }
    }

    private fun field(name: String, value: String) = "\"$name\": $value"

    private fun quoted(text: String) = JsonPrimitive(text).toString()

    /** No text at all is no model. */
    fun read(text: String): Result = try {
        Result.Ok(if (text.isBlank()) emptyList() else entries(parse(text)))
    } catch (e: Unreadable) {
        Result.Failed(e.problem)
    }

    private fun parse(text: String): JsonElement = try {
        Json.parseToJsonElement(text)
    } catch (e: SerializationException) {
        fail(CodeProblem.Kind.NOT_JSON, lineOf(e, text)?.toString().orEmpty())
    }

    /** The parser names the place only in its message. */
    private fun lineOf(e: SerializationException, text: String): Int? {
        val offset = OFFSET.find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return text.take(offset).count { it == '\n' } + 1
    }

    private val OFFSET = Regex("at offset (\\d+)")

    private fun entries(root: JsonElement): List<ModelEntry> {
        val list = root as? JsonArray ?: fail(CodeProblem.Kind.NOT_A_LIST)
        val seen = HashSet<String>()
        return list.mapIndexed { i, item ->
            val fields = item as? JsonObject ?: fail(CodeProblem.Kind.NOT_A_LIST)
            fields.keys.firstOrNull { it !in setOf(ID, NAME, LEVELS, DEFAULT) }
                ?.let { fail(CodeProblem.Kind.UNKNOWN_FIELD, it) }
            val id = text(fields[ID])?.trim()?.ifEmpty { null } ?: fail(CodeProblem.Kind.NO_ID, "${i + 1}")
            if (!seen.add(id)) fail(CodeProblem.Kind.SAME_ID, id)
            val levels = levels(fields[LEVELS], id)
            val default = fields[DEFAULT]?.takeIf { it != JsonNull }?.let(::level)
            if (default != null && default !in levels) fail(CodeProblem.Kind.DEFAULT_NOT_LISTED, default.value)
            ModelEntry(id, text(fields[NAME])?.trim().orEmpty(), levels, default)
        }
    }

    private fun levels(value: JsonElement?, id: String): List<ReasoningEffort> {
        if (value == null || value == JsonNull) return emptyList()
        val list = value as? JsonArray ?: fail(CodeProblem.Kind.NOT_LEVELS, id)
        return list.map(::level).distinct()
    }

    /** A number is fine without quotes: some providers count their levels. */
    private fun level(value: JsonElement): ReasoningEffort {
        val raw = text(value) ?: value.toString()
        return ReasoningEffort.of(raw) ?: fail(CodeProblem.Kind.BAD_LEVEL, raw)
    }

    private fun text(value: JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it != JsonNull }?.content

    private fun fail(kind: CodeProblem.Kind, about: String = ""): Nothing = throw Unreadable(CodeProblem(kind, about))
}

/** The models as code. An ID that waits in its field comes along. */
fun ProviderDraft.asCode(known: (String) -> ModelEntry): ProviderDraft =
    withNewModel(known).let { it.copy(modelsCode = ModelsCode.write(it.models)) }

/** What can be read of the code counts at once. Until it can be read again, the models from before stay. */
fun ProviderDraft.withCode(text: String): ProviderDraft =
    copy(modelsCode = text, models = (ModelsCode.read(text) as? ModelsCode.Result.Ok)?.models ?: models)

/** Back from code to rows, unless the code cannot be read. Saved models that it left out are still there. */
fun ProviderDraft.asRows(): ProviderDraft {
    if (modelsCode == null || ModelsCode.read(modelsCode) is ModelsCode.Result.Failed) return this
    return copy(modelsCode = null, models = models + savedModels.filter { s -> models.none { it.id == s.id } })
}

fun ProviderDraft.withModel(id: String, change: (ModelEntry) -> ModelEntry): ProviderDraft =
    copy(models = models.map { if (it.id == id) change(it) else it })

/** Adds the model whose ID is in the field, with what is [known] about it, and empties the field. */
fun ProviderDraft.withNewModel(known: (String) -> ModelEntry): ProviderDraft {
    val id = newModelId.trim()
    val more = if (id.isEmpty() || models.any { it.id == id }) emptyList() else listOf(known(id))
    return copy(models = models + more, newModelId = "")
}
