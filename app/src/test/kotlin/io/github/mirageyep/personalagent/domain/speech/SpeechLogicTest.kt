package io.github.mirageyep.personalagent.domain.speech

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SpeechLogicTest {
    @Test
    fun `languages are compared by language, script and region`() {
        fun match(wanted: String, vararg tags: String) = SpeechLanguages.match(wanted, tags.toList())
        assertThat(match("en-GB", "en-US", "en-GB")).isEqualTo("en-GB")
        assertThat(match("en-GB", "en-US", "en")).isEqualTo("en")
        assertThat(match("en-GB", "de-DE", "en-US")).isEqualTo("en-US")
        assertThat(match("zh-Hans", "zh-TW", "cmn-Hans-CN")).isEqualTo("cmn-Hans-CN")
        assertThat(match("zh-Hans-CN", "zh_CN")).isEqualTo("zh_CN")
        assertThat(match("zh-HK", "zh-CN", "zh-TW")).isEqualTo("zh-TW")
        assertThat(match("zh-CN", "zh-TW", "yue-HK")).isNull()
        assertThat(match("fr", "en")).isNull()
    }

    @Test
    fun `only loaded voices without the internet`() {
        fun voice(name: String, language: String, quality: Int = 300, net: Boolean = false, loaded: Boolean = true) =
            PhoneVoice(name, language, quality, net, loaded)
        val voices =
            listOf(
                voice("net", "en-GB", 500, net = true),
                voice("missing", "en-GB", 500, loaded = false),
                voice("us", "en-US", 400),
                voice("gb", "en-GB", 200),
                voice("gb2", "en-GB", 300),
                voice("cn", "zh-CN")
            )
        fun pick(language: String, preferred: String? = null) = Voices.pick(voices, language, preferred, "GB")?.name
        assertThat(pick("en")).isEqualTo("gb2")
        assertThat(pick("en", "us")).isEqualTo("us")
        assertThat(pick("en", "net")).isEqualTo("gb2")
        // The preferred voice speaks another language.
        assertThat(pick("zh", "us")).isEqualTo("cn")
        assertThat(pick("fr")).isNull()
        assertThat(Voices.pick(voices, "en", null, "AU")!!.name).isEqualTo("us")
    }

    private fun read(markdown: String) = SpokenText.pieces(markdown, "Code.").map { it.text }

    @Test
    fun `reads what a person would read`() {
        assertThat(read("# Plan\n\nRun **now**. Then `rest`!\nGood luck"))
            .containsExactly("Plan", "Run now.", "Then rest!", "Good luck").inOrder()
        assertThat(
            read("Try this:\n```kotlin\nval a = 1. b\n```\nDone.")
        ).containsExactly("Try this:", "Code.", "Done.")
            .inOrder()
        assertThat(read("```\nnever closed. x")).containsExactly("Code.")
        assertThat(
            read("- one\n- [x] two\n  goes on\n3. three")
        ).containsExactly("one", "two goes on", "three").inOrder()
        assertThat(read("| A | B |\n|---|---|\n| 1 | two |")).containsExactly("A, B", "1, two").inOrder()
        assertThat(
            read("See [the page](https://a.example/x). It says so [1](https://b.example)[†](https://c.example).")
        )
            .containsExactly("See the page.", "It says so.").inOrder()
        assertThat(read("Go to https://www.example.org/a/b?c=1 now")).containsExactly("Go to example.org now")
        assertThat(read("Pay 3.50 euros")).containsExactly("Pay 3.50 euros")
        assertThat(read("---\n\n***")).isEmpty()
    }

    @Test
    fun `Chinese sentences, and the language of each paragraph`() {
        assertThat(SpokenText.pieces("今天很好。“走吧！”他说。\n\nHello there.\n\nこんにちは\n\n안녕하세요", "代码。"))
            .containsExactly(
                Spoken("今天很好。", "zh"),
                Spoken("“走吧！”", "zh"),
                Spoken("他说。", "zh"),
                Spoken("Hello there.", null),
                Spoken("こんにちは", "ja"),
                Spoken("안녕하세요", "ko")
            ).inOrder()
        assertThat(SpokenText.pieces("用 Android Studio 打开这个项目", "x").single().language).isEqualTo("zh")
        assertThat(SpokenText.pieces("The word 好 means good in Chinese", "x").single().language).isNull()
    }

    @Test
    fun `no piece is longer than 400 characters, and none loses a word`() {
        val long = List(300) { "word$it" }.joinToString(" ")
        val pieces = read(long)
        assertThat(pieces.all { it.length <= 400 }).isTrue()
        assertThat(pieces.joinToString(" ")).isEqualTo(long)
        val smileys = "🙂".repeat(501) + "a"
        assertThat(read(smileys).joinToString("")).isEqualTo(smileys)
        assertThat(read("好".repeat(900)).map { it.length }).containsExactly(400, 400, 100).inOrder()
    }
}
