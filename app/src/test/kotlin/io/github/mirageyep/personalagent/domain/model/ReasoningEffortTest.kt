package io.github.mirageyep.personalagent.domain.model

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.db.Converters
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Test

class ReasoningEffortTest {
    @Test
    fun `values are kept as typed, and names from older versions read as today's values`() {
        assertThat(ReasoningEffort.of(" auto ")).isEqualTo(ReasoningEffort.AUTO)
        assertThat(ReasoningEffort.of("thinking-high")?.value).isEqualTo("thinking-high")
        assertThat(ReasoningEffort.of("XHIGH")).isEqualTo(ReasoningEffort.XHIGH)
        assertThat(ReasoningEffort.of("Medium")?.value).isEqualTo("Medium")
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
    }
}
