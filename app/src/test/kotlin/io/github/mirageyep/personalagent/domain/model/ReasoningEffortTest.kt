package io.github.mirageyep.personalagent.domain.model

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.db.Converters
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.testing.testModel
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Test

class ReasoningEffortTest {
    @Test
    fun `values are kept exactly as typed`() {
        assertThat(ReasoningEffort.of(" auto ")).isEqualTo(ReasoningEffort.AUTO)
        assertThat(ReasoningEffort.of("thinking-high")?.value).isEqualTo("thinking-high")
        assertThat(ReasoningEffort.of("Medium")?.value).isEqualTo("Medium")
        assertThat(ReasoningEffort.of("HIGH")?.value).isEqualTo("HIGH")
        assertThat(ReasoningEffort.of("HIGH")).isNotEqualTo(ReasoningEffort.HIGH)
        listOf("", "  ", "a,b", "two words", "x".repeat(33)).forEach { assertThat(ReasoningEffort.of(it)).isNull() }
    }

    @Test
    fun `known levels sort by strength, others after them in their own order`() {
        val custom = ReasoningEffort.of("turbo")!!
        val list = listOf(custom, ReasoningEffort.MAX, ReasoningEffort.AUTO, ReasoningEffort.LOW, ReasoningEffort.NONE)
        assertThat(list.sorted())
            .containsExactly(
                ReasoningEffort.NONE,
                ReasoningEffort.LOW,
                ReasoningEffort.MAX,
                custom,
                ReasoningEffort.AUTO
            )
            .inOrder()
        assertThat(listOf(ReasoningEffort.AUTO, ReasoningEffort.HIGH, ReasoningEffort.MEDIUM).minOrNull())
            .isEqualTo(ReasoningEffort.MEDIUM)
    }

    @Test
    fun `stored and exported as the plain value, and old exports still read`() {
        val json = Json
        val list = listOf(ReasoningEffort.HIGH, ReasoningEffort.of("auto")!!)
        assertThat(
            json.encodeToString(ListSerializer(ReasoningEffort.serializer()), list)
        ).isEqualTo("""["high","auto"]""")
        assertThat(json.decodeFromString(ListSerializer(ReasoningEffort.serializer()), """["HIGH","max"]"""))
            .containsExactly(ReasoningEffort.HIGH, ReasoningEffort.MAX)
            .inOrder()
        val db = Converters()
        assertThat(db.textToEffort("LOW")).isEqualTo(ReasoningEffort.LOW)
        assertThat(db.effortToText(ReasoningEffort.of("auto"))).isEqualTo("auto")
        assertThat(db.textToEffort(null)).isNull()
        assertThat(ReasoningEffort.ofStored("XHIGH")).isEqualTo(ReasoningEffort.XHIGH)
        assertThat(ReasoningEffort.ofStored("two words")).isNull()
    }

    /** Some APIs want capitals, and older versions stored enum names in capitals. */
    @Test
    fun `a level in capitals comes back from every store as it was typed`() {
        val typed = listOf("HIGH", "high", "Medium", "NONE", "AUTO", ":LOW", "::MAX", ":").map {
            ReasoningEffort.of(it)!!
        }
        val db = Converters()
        for (level in typed) {
            assertThat(db.textToEffort(db.effortToText(level))).isEqualTo(level)
            assertThat(Json.decodeFromString<ReasoningEffort>(Json.encodeToString(level))).isEqualTo(level)
            // Version 2.0 stops at a value that is no token, and with it at the whole backup.
            assertThat(ReasoningEffort.of(level.stored)?.value).isEqualTo(level.stored)
        }
        assertThat(typed.map { it.stored }.distinct()).hasSize(typed.size)

        val model =
            testModel(
                capabilities = ModelCapabilities(reasoning = true, reasoningEfforts = typed),
                defaults = GenerationDefaults(reasoningEffort = typed.first())
            )
        assertThat(model.toEntity().toDomain()).isEqualTo(model)
    }
}
