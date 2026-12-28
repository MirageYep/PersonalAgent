package io.github.mirageyep.personalagent.domain.search

import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.Test

class SearchTextTest {
    @Test
    fun `plain text is what a reader sees`() {
        assertThat(
            SearchText.plain("# Trip\n\nThe **long** \n run is `on` Sunday")
        ).isEqualTo("Trip The long run is on Sunday")
        assertThat(SearchText.plain("上海**天气**很好")).isEqualTo("上海天气很好")
        assertThat(SearchText.plain("cafe\u0301")).isEqualTo("caf\u00E9")
    }

    @Test
    fun `folding ignores case, accents, width and kinds of spaces and apostrophes`() {
        assertThat(SearchText.fold("CAFÉ Ångström Việt ŽLUŤ")).isEqualTo("cafe angstrom viet zlut")
        assertThat(SearchText.fold("ＡＢＣ１２！")).isEqualTo("abc12!")
        assertThat(SearchText.fold("a\u3000b\u00A0c")).isEqualTo("a b c")
        assertThat(SearchText.fold("don’t ‘so’")).isEqualTo("don't 'so'")
        // What has no plain letter stays what it is.
        assertThat(SearchText.fold("Straße × ÷ Øl ПРИВЕТ")).isEqualTo("straße × ÷ øl привет")
    }

    @Test
    fun `folding never changes the length`() {
        val random = Random(1)
        repeat(2_000) {
            val text = String(CharArray(random.nextInt(1, 40)) { random.nextInt(0x20, 0xFFFF).toChar() })
            assertThat(SearchText.fold(text)).hasLength(text.length)
        }
        assertThat(SearchText.fold("İ🧁")).hasLength(3)
    }

    @Test
    fun `words, and pairs of Chinese characters`() {
        assertThat(SearchText.terms("Don’t run, RUN 5km!")).containsExactly("don", "t", "run", "5km")
        assertThat(SearchText.terms("上海天气")).containsExactly("上海", "海天", "天气", "气")
        assertThat(SearchText.terms("买iPhone手机")).containsExactly("买", "iphone", "手机", "机")
        assertThat(SearchText.terms("菜")).containsExactly("菜")
        assertThat(SearchText.terms("🧁 … — ・")).isEmpty()
        assertThat(SearchText.terms("x".repeat(60))).containsExactly("x".repeat(40))
        // Characters outside of the basic plane are never cut in half.
        assertThat(SearchText.terms("𝒳".repeat(60)).single().codePointCount(0, 80)).isEqualTo(40)
    }
}
