package io.github.mirageyep.personalagent.domain.threads

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.testConversation
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test

class ThreadLogicTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `threads are grouped by calendar day, pinned first`() {
        val now = at("2026-12-14T00:30")
        val list =
            listOf(
                testConversation("older", at("2026-12-06T23:59")),
                testConversation("week", at("2026-12-07T00:01")),
                testConversation("yesterday", at("2026-12-13T23:59")), // half an hour ago, but another day
                testConversation("today", at("2026-12-14T00:01")),
                testConversation("pinned", at("2020-01-01T00:00")).copy(pinned = true),
                testConversation("later", at("2026-12-14T00:20"))
            )
        val groups = ThreadGroups.of(list, now, zone).map { (g, c) -> g to c.map { it.id } }
        assertThat(groups)
            .containsExactly(
                ThreadGroup.PINNED to listOf("pinned"),
                ThreadGroup.TODAY to listOf("later", "today"),
                ThreadGroup.YESTERDAY to listOf("yesterday"),
                ThreadGroup.LAST_7_DAYS to listOf("week"),
                ThreadGroup.OLDER to listOf("older")
            ).inOrder()
        assertThat(ThreadGroups.of(emptyList(), now, zone)).isEmpty()
    }

    @Test
    fun `markdown becomes readable text and code is left alone`() {
        val md =
            """
            ## Plan for **week 3**

            Sure, *easy* pace and ~~no~~ `a_b * c` strides. See [the guide](https://x.y) or [https://x.y](https://x.y).

            > Slow is fine.

            - one
            2. two

            | Day | Km |
            |-----|----|
            | Wed | 6  |

            ---

            ```kotlin
            # not a heading
            val a = b ** c // **kept**
            ```
            2 * 3 * 4 and snake_case_name stay
            """.trimIndent()
        val text = MarkdownText.strip(md)
        assertThat(text).startsWith("Plan for week 3\n\nSure, easy pace and no a_b * c strides.")
        assertThat(text).contains("See the guide (https://x.y) or https://x.y.")
        assertThat(text).contains("Slow is fine.\n\n- one\n2. two")
        assertThat(text).contains("| Day | Km |\n| Wed | 6  |")
        assertThat(text).contains("# not a heading\nval a = b ** c // **kept**")
        assertThat(text).contains("2 * 3 * 4 and snake_case_name stay")
        assertThat(text).doesNotContain("```")
        assertThat(text).doesNotContain("---")
        assertThat(MarkdownText.strip("```\nunfinished")).isEqualTo("unfinished")
    }

    @Test
    fun `excerpts surround the match and mark it`() {
        val long = "word ".repeat(40) + "the **Long Run** is on Sunday " + "tail ".repeat(60)
        val e = Snippets.around(long, "long run")
        assertThat(e.text).startsWith("…word")
        assertThat(e.text).endsWith("…")
        assertThat(e.text.substring(e.match!!)).isEqualTo("Long Run")
        assertThat(e.text.length).isLessThan(150)

        val start = Snippets.around("Long run first", "LONG")
        assertThat(start.text).isEqualTo("Long run first")
        assertThat(start.match).isEqualTo(0..3)

        val cjk = Snippets.around("很".repeat(100) + "长跑" + "好".repeat(10), "长跑")
        assertThat(cjk.text.substring(cjk.match!!)).isEqualTo("长跑")

        // The text matched in the database only through a marker; nothing to highlight.
        assertThat(Snippets.around("a **b** c", "**b").match).isNull()
        assertThat(Snippets.around("", "x").text).isEmpty()
    }

    @Test
    fun `file names are safe`() {
        assertThat(ThreadMarkdown.fileName("a/b: \"c\"?\n")).isEqualTo("a b c")
        assertThat(ThreadMarkdown.fileName("  ..")).isEqualTo("Cupcake")
        assertThat(ThreadMarkdown.fileName(null)).isEqualTo("Cupcake")
    }
}
