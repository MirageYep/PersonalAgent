package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.testModel
import org.junit.Test

class ModelEntriesTest {
    private fun level(value: String) = ReasoningEffort.of(value)!!

    private fun levels(vararg values: String) = values.map(::level)

    private val opus = ModelEntry("claude-opus-5-6", "Claude Opus 5.6", levels("low", "high", "max"), level("high"))
    private val own = ModelEntry("my/model:1", "", levels("turbo", "slow"))

    private val code =
        """
        [
          {
            "id": "claude-opus-5-6",
            "name": "Claude Opus 5.6",
            "thinkingLevels": ["low", "high", "max"],
            "defaultLevel": "high"
          },
          {
            "id": "my/model:1",
            "thinkingLevels": ["turbo", "slow"]
          }
        ]
        """.trimIndent()

    private fun read(text: String) = (ModelsCode.read(text) as ModelsCode.Result.Ok).models

    @Test
    fun `models become code and come back the same`() {
        assertThat(ModelsCode.write(listOf(opus, own))).isEqualTo(code)
        assertThat(read(code)).containsExactly(opus, own).inOrder()
        val odd = own.copy(name = "A \"quoted\" name\\ 模型")
        assertThat(read(ModelsCode.write(listOf(odd)))).containsExactly(odd)
    }

    @Test
    fun `no text is no model, and only the ID is needed`() {
        assertThat(ModelsCode.write(emptyList())).isEmpty()
        assertThat(read(" \n")).isEmpty()
        assertThat(read("[]")).isEmpty()
        assertThat(read("""[{"id": " a "}]""")).containsExactly(ModelEntry("a"))
        assertThat(read("""[{"id": "a", "name": null, "thinkingLevels": null, "defaultLevel": null}]"""))
            .containsExactly(ModelEntry("a"))
    }

    @Test
    fun `levels keep their order and spelling, count once and may be numbers`() {
        val text = """[{"id": "a", "thinkingLevels": ["HIGH", "low", 3, "low", "high"], "defaultLevel": "HIGH"}]"""
        val entry = read(text).single()
        assertThat(entry).isEqualTo(ModelEntry("a", "", levels("HIGH", "low", "3", "high"), level("HIGH")))
        assertThat(entry.levels.map { it.value }).containsExactly("HIGH", "low", "3", "high").inOrder()
        assertThat(ModelsCode.write(listOf(entry))).contains("[\"HIGH\", \"low\", \"3\", \"high\"]")
    }

    @Test
    fun `a mistake is named with its place`() {
        val mistakes =
            mapOf(
                "[\n  {\n    \"id\": \"a\",,\n  }\n]" to CodeProblem(CodeProblem.Kind.NOT_JSON, "3"),
                "[" to CodeProblem(CodeProblem.Kind.NOT_JSON, "1"),
                """{"id": "a"}""" to CodeProblem(CodeProblem.Kind.NOT_A_LIST),
                """["a"]""" to CodeProblem(CodeProblem.Kind.NOT_A_LIST),
                """[{"id": "a", "levels": []}]""" to CodeProblem(CodeProblem.Kind.UNKNOWN_FIELD, "levels"),
                """[{"id": "a"}, {"id": " "}]""" to CodeProblem(CodeProblem.Kind.NO_ID, "2"),
                """[{"name": "A"}]""" to CodeProblem(CodeProblem.Kind.NO_ID, "1"),
                """[{"id": "a"}, {"id": "a"}]""" to CodeProblem(CodeProblem.Kind.SAME_ID, "a"),
                """[{"id": "a", "thinkingLevels": "low"}]""" to CodeProblem(CodeProblem.Kind.NOT_LEVELS, "a"),
                """[{"id": "a", "thinkingLevels": ["very deep"]}]""" to
                    CodeProblem(CodeProblem.Kind.BAD_LEVEL, "very deep"),
                """[{"id": "a", "thinkingLevels": ["low"], "defaultLevel": "high"}]""" to
                    CodeProblem(CodeProblem.Kind.DEFAULT_NOT_LISTED, "high")
            )
        for ((text, problem) in mistakes) {
            assertWithMessage(text).that(ModelsCode.read(text)).isEqualTo(ModelsCode.Result.Failed(problem))
        }
    }

    @Test
    fun `an entry changes name and levels and nothing else`() {
        val model = testModel(modelId = "my/model:1", displayName = "Mine", enabled = false)
        val changed = own.applyTo(model)
        assertThat(changed).isEqualTo(
            model.copy(
                enabled = true,
                capabilities = ModelCapabilities(reasoning = true, reasoningEfforts = levels("turbo", "slow"))
            )
        )
        assertThat(ModelEntry.of(changed)).isEqualTo(own.copy(name = "Mine"))
        assertThat(own.copy(name = "Yours", default = level("slow")).applyTo(model))
            .isEqualTo(
                changed.copy(displayName = "Yours", defaults = GenerationDefaults(reasoningEffort = level("slow")))
            )
    }

    @Test
    fun `a name that only repeats the ID is left out, so it cannot stay behind when the ID changes`() {
        val model = testModel(modelId = "mine", displayName = "mine", capabilities = ModelCapabilities())
        val entry = ModelEntry.of(model)
        assertThat(entry).isEqualTo(ModelEntry("mine"))
        assertThat(ModelsCode.write(listOf(entry))).doesNotContain("name")
        assertThat(entry.applyTo(model)).isEqualTo(model)
        assertThat(
            ModelEntry.of(ModelInfo("mine", "mine", ModelCapabilities(), null, null, null))
        ).isEqualTo(ModelEntry("mine"))
    }

    @Test
    fun `levels that wait while Reasoning is off are not shown and not lost`() {
        val caps = ModelCapabilities(reasoning = false, reasoningEfforts = levels("low", "high"))
        val model = testModel(capabilities = caps, defaults = GenerationDefaults(reasoningEffort = level("high")))
        val entry = ModelEntry.of(model)
        assertThat(entry.levels).isEmpty()
        assertThat(entry.default).isNull()
        assertThat(entry.applyTo(model)).isEqualTo(model)
        assertThat(entry.copy(name = "New").applyTo(model)).isEqualTo(model.copy(displayName = "New"))

        // Without levels a model that thinks goes on thinking, only without a choice.
        val thinking = testModel(capabilities = caps.copy(reasoning = true))
        assertThat(ModelEntry(thinking.modelId).applyTo(thinking).capabilities)
            .isEqualTo(caps.copy(reasoning = true, reasoningEfforts = emptyList()))
    }

    @Test
    fun `offering none means that the API takes it`() {
        val model = testModel(capabilities = ModelCapabilities(reasoning = true, canDisableReasoning = false))
        val entry = ModelEntry(model.modelId, "", levels("none", "low"))
        assertThat(entry.applyTo(model).capabilities.canDisableReasoning).isTrue()
    }

    private val known = { id: String -> ModelEntry(id, "Known $id") }

    @Test
    fun `rows and code are the same models`() {
        val draft = ProviderDraft(models = listOf(opus), newModelId = " b ")
        val shown = draft.asCode(known)
        // What was typed as an ID is not lost.
        assertThat(shown.newModelId).isEmpty()
        assertThat(read(shown.modelsCode!!)).containsExactly(opus, ModelEntry("b", "Known b")).inOrder()

        val broken = shown.withCode("[")
        assertThat(broken.models).isEqualTo(shown.models)
        assertThat(broken.asRows()).isEqualTo(broken)

        val fixed = broken.withCode(ModelsCode.write(listOf(own)))
        assertThat(fixed.models).containsExactly(own)
        assertThat(fixed.asRows()).isEqualTo(fixed.copy(modelsCode = null))
    }

    @Test
    fun `saved models that the code leaves out are still there`() {
        val draft = ProviderDraft(models = listOf(opus, own), savedModels = listOf(opus)).asCode(known)
        val changed = own.copy(levels = levels("slow"))
        val back = draft.withCode(ModelsCode.write(listOf(changed))).asRows()
        assertThat(back.models).containsExactly(changed, opus).inOrder()
    }

    @Test
    fun `an ID that is there already is not added again`() {
        val draft = ProviderDraft(models = listOf(opus), newModelId = opus.id)
        assertThat(draft.withNewModel(known)).isEqualTo(draft.copy(newModelId = ""))
        assertThat(draft.copy(newModelId = "  ").withNewModel(known).models).containsExactly(opus)
    }

    @Test
    fun `a level goes to its place by strength, and the others stay where the user put them`() {
        assertThat(level("high").addedTo(levels("a", "low", "max"))).isEqualTo(levels("a", "low", "high", "max"))
        assertThat(level("minimal").addedTo(levels("fast", "low"))).isEqualTo(levels("fast", "minimal", "low"))
        assertThat(level("turbo").addedTo(levels("low", "auto"))).isEqualTo(levels("low", "auto", "turbo"))
        assertThat(level("low").addedTo(levels("max", "low"))).isEqualTo(levels("max", "low"))
        // Whoever only taps the common ones gets them in order, whatever the order of the taps.
        val common = ReasoningEffort.COMMON
        val taps = common.flatMap { a -> common.flatMap { b -> common.map { c -> listOf(a, b, c) } } }
        for (tapped in taps) {
            val picked = tapped.fold(emptyList<ReasoningEffort>()) { list, level -> level.addedTo(list) }
            assertThat(picked).isEqualTo(tapped.distinct().sorted())
        }
    }
}
