package io.github.mirageyep.personalagent.domain.speech

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage.State
import io.github.mirageyep.personalagent.domain.speech.VoiceChoice.Offer
import org.junit.Test

class SpeechLogicTest {
    private val app = Recognizer.SpeechApp("app", "Speech")
    private val phone = listOf("de-DE", "en-GB")

    private fun onPhone(vararg languages: Pair<String, State>) =
        Offer(Recognizer.OnPhone, languages.map { SpeechLanguage(it.first, it.second) })

    private fun pick(vararg offers: Offer, chosen: String? = null, refused: Set<Recognizer> = emptySet()) =
        VoiceChoice.pick(offers.toList(), chosen, phone, refused)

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
        assertThat(SpeechLanguages.normal("cmn-Hans-CN")).isEqualTo(SpeechLanguages.normal("zh_CN"))
    }

    @Test
    fun `the phone comes first, and an app where the phone cannot do it`() {
        val anyApp = Offer(app, null)
        assertThat(pick()).isEqualTo(VoiceChoice.Nobody)
        // The first of the phone's languages.
        assertThat(pick(anyApp, onPhone("en-US" to State.READY, "de-DE" to State.READY)))
            .isEqualTo(VoiceChoice.Listen(Recognizer.OnPhone, "de-DE"))
        // The phone does not have it: the next language of the phone counts.
        assertThat(pick(onPhone("en-US" to State.READY))).isEqualTo(VoiceChoice.Listen(Recognizer.OnPhone, "en-US"))
        // One that does not say is tried.
        assertThat(pick(Offer(Recognizer.OnPhone, null), chosen = "zh-CN"))
            .isEqualTo(VoiceChoice.Listen(Recognizer.OnPhone, "zh-CN"))
        assertThat(pick(onPhone("de-DE" to State.LOADABLE)))
            .isEqualTo(VoiceChoice.Load(Recognizer.OnPhone, "de-DE", loading = false, other = null))
        assertThat(pick(onPhone("de-DE" to State.LOADING), anyApp))
            .isEqualTo(
                VoiceChoice.Load(Recognizer.OnPhone, "de-DE", loading = true, other = VoiceChoice.Listen(app, "de-DE"))
            )
        assertThat(pick(onPhone("en-US" to State.READY), anyApp, chosen = "zh-CN"))
            .isEqualTo(VoiceChoice.Listen(app, "zh-CN"))
        assertThat(pick(anyApp)).isEqualTo(VoiceChoice.Listen(app, "de-DE"))
        assertThat(pick(onPhone("en-US" to State.READY), chosen = "zh-CN")).isEqualTo(VoiceChoice.NoLanguage("zh-CN"))
        assertThat(pick(Offer(Recognizer.OnPhone, null), anyApp, refused = setOf(Recognizer.OnPhone)))
            .isEqualTo(VoiceChoice.Listen(app, "de-DE"))
        // The phone itself has no servers.
        assertThat(pick(onPhone("de-DE" to State.ONLINE))).isEqualTo(VoiceChoice.NoLanguage("de-DE"))
        assertThat(pick(Offer(app, listOf(SpeechLanguage("de-DE", State.ONLINE)))))
            .isEqualTo(VoiceChoice.Listen(app, "de-DE"))
        val load = SpeechLanguage("de-DE", State.LOADABLE)
        assertThat(pick(Offer(app, listOf(load, SpeechLanguage("de-DE", State.ONLINE)))))
            .isEqualTo(VoiceChoice.Listen(app, "de-DE"))
        assertThat(
            pick(Offer(app, listOf(load)))
        ).isEqualTo(VoiceChoice.Load(app, "de-DE", loading = false, other = null))
    }

    @Test
    fun `heard text gets the spaces it needs`() {
        assertThat(Dictation.join("", " hello ", "")).isEqualTo("hello")
        assertThat(Dictation.join("Buy", "some milk", "today")).isEqualTo(" some milk ")
        assertThat(Dictation.join("Buy ", "some milk", " today")).isEqualTo("some milk")
        assertThat(Dictation.join("Buy.", "Then go", ", please")).isEqualTo(" Then go")
        assertThat(Dictation.join("今天", "天气很好", "吗")).isEqualTo("天气很好")
        assertThat(Dictation.join("你好，", "world", "再见")).isEqualTo("world")
        assertThat(Dictation.join("one\n", "two", "\nthree")).isEqualTo("two")
        assertThat(Dictation.join("one (", "two", ")")).isEqualTo("two")
        assertThat(Dictation.join("one", "  ", "two")).isEmpty()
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
