package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import org.junit.Test

/** What is said at a question when the level or the persona changes (PLAN §9.6.7). */
class SettingsChangesTest {
    private val first = TurnSettings(ReasoningEffort.MEDIUM, "Cupcake")
    private val hard = first.copy(level = ReasoningEffort.MAX)
    private val ada = first.copy(persona = "Ada")
    private val start = ChatStart(first, anewSystem = "You are Ada.", anewEffort = ReasoningEffort.MAX)

    private fun changes(vararg asked: TurnSettings?) = start.changes(asked.toList())

    @Test
    fun `nothing is said while nothing changes`() {
        assertThat(changes()).isEmpty()
        assertThat(changes(first, null, first)).containsExactly(null, null, null)
    }

    @Test
    fun `a level, a persona, both, and back again, each only where it begins`() {
        assertThat(changes(first, null, hard, null, hard, null, first))
            .containsExactly(
                null,
                null,
                SettingsChange(ReasoningEffort.MAX, null),
                null,
                null,
                null,
                SettingsChange(ReasoningEffort.MEDIUM, null)
            ).inOrder()
        assertThat(changes(first, ada, first))
            .containsExactly(null, SettingsChange(null, "Ada"), SettingsChange(null, "Cupcake")).inOrder()
        assertThat(changes(first, ada.copy(level = ReasoningEffort.LOW)))
            .containsExactly(null, SettingsChange(ReasoningEffort.LOW, "Ada")).inOrder()
    }

    @Test
    fun `a question whose answer has no record goes on with what was before`() {
        assertThat(changes(hard, null, null, hard, first))
            .containsExactly(
                SettingsChange(ReasoningEffort.MAX, null),
                null,
                null,
                null,
                SettingsChange(ReasoningEffort.MEDIUM, null)
            ).inOrder()
    }

    @Test
    fun `a list cut at its beginning says everything again that still holds`() {
        val asked = listOf(first, ada, ada.copy(level = ReasoningEffort.MAX))
        assertThat(start.changes(asked.drop(2))).containsExactly(SettingsChange(ReasoningEffort.MAX, "Ada"))
    }

    @Test
    fun `begun anew has the settings of now at the top and nothing further down`() {
        val plain = listOf(LlmMessage.user("a"), LlmMessage.assistant("b"), LlmMessage.user("c"))
        val request =
            ChatRequest(
                "m",
                "You are Cupcake.",
                listOf(plain[0].copy(settings = first), plain[1], plain[2].copy(settings = hard)),
                100,
                start = start
            )
        assertThat(request.begunAnew())
            .isEqualTo(ChatRequest("m", "You are Ada.", plain, 100, reasoningEffort = ReasoningEffort.MAX))
        val untouched = request.copy(start = null)
        assertThat(untouched.begunAnew()).isSameInstanceAs(untouched)
    }
}
