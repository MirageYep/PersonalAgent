package io.github.mirageyep.personalagent.domain.search

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.random.Random
import org.junit.Test

class SearchQueryTest {
    private fun query(typed: String) = SearchQuery.of(typed)!!

    private fun finds(typed: String, text: String, anywhere: Boolean = false) =
        query(typed).find(SearchText.plain(text), anywhere) != null

    @Test
    fun `every row of the plan's table`() {
        assertThat(finds("weekend trip", "a trip at the weekend")).isTrue()
        assertThat(finds("weekend trip", "a trip")).isFalse()
        for (text in listOf("a week", "weekly", "the weekend")) assertThat(finds("week", text)).isTrue()
        for (typed in listOf("\"long run\"", "“long run”", "\"long run", "＂long  run＂")) {
            assertThat(finds(typed, "The long\nrun is on Sunday")).isTrue()
            assertThat(finds(typed, "a run that is long")).isFalse()
        }
        assertThat(finds("上海 天气", "今天天气，上海")).isTrue()
        assertThat(finds("上海天气", "上海天气")).isTrue()
        assertThat(finds("上海天气", "上海的天气")).isFalse()
        assertThat(finds("菜", "菜单")).isTrue()
        assertThat(finds("菜", "做菜")).isTrue()
        assertThat(finds("iPhone手机", "买iPhone手机壳")).isTrue()
        assertThat(finds("iphone", "买iPhone手机壳")).isTrue()
        assertThat(finds("50%", "save 50% now")).isTrue()
        assertThat(finds("50%", "save 50 dollars")).isFalse()
        assertThat(finds("r_n", "a run")).isFalse()
        assertThat(finds("C++", "I like C++ and C")).isTrue()
        assertThat(finds("C++", "I like C")).isFalse()
        assertThat(finds("cafe", "the Café")).isTrue()
        assertThat(finds("ＡＢＣ", "abc")).isTrue()
        assertThat(finds("don't", "I don’t know")).isTrue()
        assertThat(finds("ather", "nice weather")).isFalse()
        assertThat(finds("ather", "nice weather", anywhere = true)).isTrue()
        assertThat(finds("🧁", "a 🧁 for you")).isTrue()
        for (typed in listOf("", "  ", "\"", "“ ”", "\"\"")) assertThat(SearchQuery.of(typed)).isNull()
    }

    @Test
    fun `places are in order and do not overlap`() {
        val text = "Running to the run, then rerun"
        assertThat(query("run").find(text)).containsExactly(0..2, 15..17, 27..29).inOrder()
        assertThat(query("run").find(text, anywhere = false)).containsExactly(0..2, 15..17).inOrder()
        assertThat(query("running run").find(text, anywhere = false)).containsExactly(0..6, 15..17).inOrder()
        assertThat(query("ab bc").find("abc abc")).containsExactly(0..2, 4..6).inOrder()
        assertThat(query("then nothing").find(text)).isNull()
    }

    @Test
    fun `at most eight parts of a hundred characters`() {
        assertThat(query("a b c d e f g h i j").parts).containsExactly("a", "b", "c", "d", "e", "f", "g", "h").inOrder()
        assertThat(query("x".repeat(101)).parts.single()).hasLength(100)
        assertThat(query("x".repeat(99) + "🧁").parts.single()).hasLength(99)
        assertThat(query("run Run RUN").parts).containsExactly("run")
    }

    @Test
    fun `what the index and LIKE are asked for`() {
        assertThat(query("Long RUN").match).isEqualTo("\"long*\" \"run*\"")
        assertThat(query("\"long run\"").match).isEqualTo("\"long\" \"run*\"")
        assertThat(query("foo.bar").match).isEqualTo("\"foo\" \"bar*\"")
        assertThat(query("foo.").match).isEqualTo("\"foo\"")
        assertThat(query("上海天气").match).isEqualTo("\"上海\" \"海天\" \"天气\"")
        assertThat(query("菜").match).isEqualTo("\"菜*\"")
        assertThat(query("买iPhone").match).isEqualTo("\"买*\" \"iphone*\"")
        assertThat(query("%").match).isNull()
        // Words that mean something to FTS are plain words, and nothing breaks out of the quotation marks.
        assertThat(query("or near * -x terms:x").match).isEqualTo("\"or*\" \"near*\" \"x*\" \"terms\"")
        assertThat(query("to don’t Café").longest).isEqualTo("Café")
        assertThat(query("don’t").longest).isEqualTo("don")
    }

    @Test
    fun `a long Chinese run gets a tip`() {
        assertThat(query("上海天气").isLongRun).isTrue()
        assertThat(query("上海 天气").isLongRun).isFalse()
        assertThat(query("weather").isLongRun).isFalse()
    }

    /** Whatever is found has all words that the index is asked for: otherwise the index would hide it. */
    @Test
    fun `the index is never asked for more than a text has`() {
        val random = Random(7)
        val pieces =
            listOf(
                "run", "Running", "café", "上海", "天气", "菜", "iPhone", "50%", "C++", "a_b", "don’t", "🧁", "**bold**",
                ".", "\n", "\"", "𝒳y", "x".repeat(45), "ＡＢ", "ー", "é\u0301", "・", "\u0000"
            )

        fun text(max: Int) = (0..random.nextInt(max)).joinToString("") {
            pieces.random(random) + if (random.nextBoolean()) " " else ""
        }
        var found = 0
        repeat(20_000) {
            val plain = SearchText.plain(text(12))
            // Half of the queries are cut out of the text.
            val typed =
                if (random.nextBoolean() && plain.isNotEmpty()) {
                    // By whole characters: nobody can type half of one.
                    val chars = plain.codePoints().toArray()
                    val from = random.nextInt(chars.size)
                    String(chars, from, minOf(chars.size - from, random.nextInt(1, 20)))
                } else {
                    text(3)
                }
            val query = SearchQuery.of(typed) ?: return@repeat
            if (query.find(plain, anywhere = false) == null) return@repeat
            found++
            val terms = SearchText.terms(plain)
            val asked = query.match?.split(' ').orEmpty().map { it.trim('"') }
            for (word in asked) {
                val there = if (word.endsWith("*")) terms.any { it.startsWith(word.dropLast(1)) } else word in terms
                assertWithMessage("<$typed> in <$plain>: $word of $terms").that(there).isTrue()
            }
        }
        assertThat(found).isGreaterThan(3_000)
    }
}
