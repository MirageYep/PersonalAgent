package io.github.mirageyep.personalagent.feature.modes

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.testMode
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import org.junit.Test

class ModeCatalogTest {
    private val levels =
        ModelCapabilities(
            reasoning = true,
            reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
            canDisableReasoning = false
        )
    private val personas = BuiltinPersonas.all(0)
    private val settings = AppSettings(activeModelRef = "sonnet")

    private fun catalog(vararg modes: ChatMode) = ModeCatalog(
        modes.toList(),
        listOf(testProvider(), testProvider("p2", enabled = false)),
        listOf(
            testModel("sonnet", displayName = "Sonnet"),
            testModel("opus", displayName = "Opus", capabilities = levels),
            testModel("off", displayName = "Haiku", enabled = false),
            testModel("gone-dark", providerId = "p2", displayName = "Gemini")
        ),
        personas
    )

    @Test
    fun `a row names what the mode sets, and nothing else`() {
        val coach = personas.first { it.id == BuiltinPersonas.COACH_ID }
        val rows =
            catalog(
                testMode("all", coach.id, "opus", ReasoningEffort.HIGH, name = "Deep work"),
                testMode("none"),
                testMode("deleted", "deleted", "deleted", ReasoningEffort.LOW),
                testMode("model off", modelRef = "off"),
                testMode("provider off", modelRef = "gone-dark"),
                testMode("not its level", modelRef = "opus", effort = ReasoningEffort.MAX)
            ).rows(settings)
        assertThat(rows)
            .containsExactly(
                ModeUi("all", "Deep work", coach.name, "Opus", effort = ReasoningEffort.HIGH),
                ModeUi("none", "none"),
                ModeUi("deleted", "deleted", effort = ReasoningEffort.LOW),
                ModeUi("model off", "model off", model = "Haiku", modelOff = true),
                ModeUi("provider off", "provider off", model = "Gemini", modelOff = true),
                ModeUi("not its level", "not its level", model = "Opus")
            ).inOrder()
    }

    @Test
    fun `a mode is current when choosing it would change nothing`() {
        val all =
            catalog(
                testMode("defaults"),
                testMode("the same, spelled out", BuiltinPersonas.COMPANION_ID, "sonnet"),
                testMode("falls back to the same", modelRef = "off", effort = ReasoningEffort.HIGH),
                testMode("deep", modelRef = "opus", effort = ReasoningEffort.HIGH),
                testMode("coach", BuiltinPersonas.COACH_ID)
            )

        fun current(persona: String?, model: String?, effort: ReasoningEffort?, s: AppSettings = settings) =
            all.rows(s, now = all.next(persona, model, effort, s)).filter { it.current }.map { it.id }
        val same = listOf("defaults", "the same, spelled out", "falls back to the same")
        assertThat(current(null, null, null)).isEqualTo(same)
        assertThat(current(BuiltinPersonas.COMPANION_ID, "sonnet", null)).isEqualTo(same)
        assertThat(current(null, "opus", ReasoningEffort.HIGH)).containsExactly("deep")
        assertThat(current(null, "opus", ReasoningEffort.LOW)).isEmpty()
        assertThat(current(BuiltinPersonas.COACH_ID, null, null)).containsExactly("coach")
        // Another default: the spelled-out mode no longer gives the same reply.
        assertThat(current(null, null, null, AppSettings(activeModelRef = "opus")))
            .containsExactly("defaults")
        assertThat(all.rows(settings).filter { it.current }).isEmpty()
    }
}
