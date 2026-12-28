package io.github.mirageyep.personalagent.domain.threads

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.search.SearchQuery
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
        val e = around(long, "\"long run\"")
        assertThat(e.text).startsWith("…word")
        assertThat(e.text).endsWith("…")
        assertThat(e.marked()).containsExactly("Long Run")
        assertThat(e.text.length).isLessThan(150)

        val start = around("Long run first", "LONG")
        assertThat(start.text).isEqualTo("Long run first")
        assertThat(start.matches).containsExactly(0..3)

        val cjk = around("很".repeat(100) + "长跑" + "好".repeat(10), "长跑")
        assertThat(cjk.marked()).containsExactly("长跑")

        // The middle of a word is marked only if no word begins like that.
        assertThat(around("rerun and run", "run").matches).containsExactly(10..12)
        assertThat(around("a rerun", "run").marked()).containsExactly("run")
        assertThat(around("a **b** c", "nothing").matches).isEmpty()
        assertThat(around("", "x").text).isEmpty()
    }

    @Test
    fun `an excerpt shows the most words together, and cuts marks at its end`() {
        val far = "tea first. " + "word ".repeat(60) + "then tea with milk. " + "tail ".repeat(40) + "milk and tea"
        assertThat(around(far, "milk tea").marked()).containsExactly("tea", "milk").inOrder()
        assertThat(around(far, "milk tea").text).contains("then tea with milk")
        // Of equal ones the first.
        assertThat(around("tea " + "word ".repeat(60) + "tea", "tea").text).startsWith("tea word")

        val long = around("x".repeat(100) + " " + "y".repeat(100), "\"" + "y".repeat(100) + "\"")
        assertThat(long.text.last()).isEqualTo('y')
        val cut = around("a " + "z".repeat(200), "z".repeat(100))
        assertThat(cut.matches.last().last).isLessThan(cut.text.length - 1)
        repeat(300) { n ->
            val text = "ab ".repeat(n)
            around(text, "ab").run { matches.forEach { assertThat(this.text.substring(it)).isEqualTo("ab") } }
        }
    }

    private fun around(markdown: String, typed: String) = Snippets.around(markdown, SearchQuery.of(typed)!!)

    private fun Snippets.Excerpt.marked() = matches.map { text.substring(it) }

    @Test
    fun `file names are safe`() {
        assertThat(ThreadMarkdown.fileName("a/b: \"c\"?\n")).isEqualTo("a b c")
        assertThat(ThreadMarkdown.fileName("  ..")).isEqualTo("Cupcake")
        assertThat(ThreadMarkdown.fileName(null)).isEqualTo("Cupcake")
    }
}
