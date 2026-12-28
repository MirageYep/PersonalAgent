package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.llm.MidChatSupport
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import org.junit.Test

/** When a chat goes on as it began, and what is remembered of it (PLAN §9.6.7). */
class ChatOpeningsTest {
    private val first = ChatOpenings.Choice("cupcake", "h1", ReasoningEffort.MEDIUM)
    private val hard = first.copy(level = ReasoningEffort.MAX)
    private val ada = ChatOpenings.Choice("ada", "h2", ReasoningEffort.MEDIUM)
    private val both = MidChatSupport(level = true, persona = true, ReasoningEffort.MEDIUM, lifetimeMs = 1_000)

    private fun opening(vararg answers: Pair<String, ChatOpenings.Choice>, start: ChatOpenings.Choice = first) =
        ChatOpenings.Opening("head", null, start, answers.toMap(), sentAt = 5_000)

    private fun ChatOpenings.Opening.goesOn(
        now: ChatOpenings.Choice,
        support: MidChatSupport = both,
        at: Long = 5_500,
        continued: String? = null
    ) = goesOn(now, answers.keys.toList(), continued, support, at)

    @Test
    fun `as long as the cache lives, a clock set back ends it`() {
        val opening = opening("a" to first)
        assertThat(opening.goesOn(hard, at = 5_000)).isTrue()
        assertThat(opening.goesOn(hard, at = 6_000)).isTrue()
        assertThat(opening.goesOn(hard, at = 6_001)).isFalse()
        assertThat(opening.goesOn(hard, at = 4_999)).isFalse()
    }

    @Test
    fun `a level needs a model that takes one, wherever in the path it changed`() {
        val personaOnly = both.copy(level = false)
        assertThat(opening("a" to first).goesOn(hard, personaOnly)).isFalse()
        assertThat(opening("a" to hard).goesOn(first, personaOnly)).isFalse()
        assertThat(opening("a" to first).goesOn(ada, personaOnly)).isTrue()
        // An answer in another branch does not count.
        val elsewhere = opening("a" to first, "b" to hard)
        assertThat(elsewhere.goesOn(first, listOf("a"), null, personaOnly, 5_500)).isTrue()
    }

    @Test
    fun `off, auto and typed levels cannot be said, but can stay`() {
        listOf("none", "auto", "ultra").map { ReasoningEffort.of(it)!! }.forEach { level ->
            val other = first.copy(level = level)
            assertWithMessage("to $level").that(opening("a" to first).goesOn(other)).isFalse()
            assertWithMessage("from $level").that(opening("a" to other, start = other).goesOn(first)).isFalse()
            assertWithMessage("always $level").that(opening("a" to other, start = other).goesOn(other)).isTrue()
        }
    }

    @Test
    fun `a persona needs a model that takes one, and an edited text is another persona`() {
        val levelOnly = both.copy(persona = false)
        assertThat(opening("a" to first).goesOn(ada, levelOnly)).isFalse()
        assertThat(opening("a" to first).goesOn(first.copy(persona = "edited"), levelOnly)).isFalse()
        assertThat(opening("a" to first).goesOn(hard, levelOnly)).isTrue()
    }

    @Test
    fun `a continued answer keeps its settings, however long it paused`() {
        val opening = opening("a" to first, "b" to hard)
        assertThat(opening.goesOn(hard, continued = "b", at = 900_000)).isTrue()
        assertThat(opening.goesOn(first, continued = "b")).isFalse()
        assertThat(opening.goesOn(first, continued = "unknown")).isFalse()
    }

    @Test
    fun `one record for each chat and model, the twenty used last`() {
        val openings = ChatOpenings()
        openings.put("c0", "m1", opening())
        openings.put("c0", "m2", opening("a" to hard))
        assertThat(openings.of("c0", "m1")?.answers).isEmpty()
        assertThat(openings.of("c0", "m2")?.answers).hasSize(1)
        for (i in 1..18) openings.put("c$i", "m1", opening())
        openings.of("c0", "m1")
        openings.put("new", "m1", opening())
        assertThat(openings.of("c0", "m2")).isNull()
        assertThat(openings.of("c0", "m1")).isNotNull()
        assertThat(openings.of("c1", "m1")).isNotNull()
        openings.clear()
        assertThat(openings.of("c0", "m1")).isNull()
    }

    @Test
    fun `a hash knows where one part ends`() {
        assertThat(ChatOpenings.hash("ab", "c")).isNotEqualTo(ChatOpenings.hash("a", "bc"))
        assertThat(ChatOpenings.hash("ab", "c")).isEqualTo(ChatOpenings.hash("ab", "c"))
        assertThat(ChatOpenings.hash("x")).hasLength(64)
    }
}
