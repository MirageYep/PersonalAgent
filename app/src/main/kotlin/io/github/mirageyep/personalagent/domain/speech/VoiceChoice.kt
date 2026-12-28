package io.github.mirageyep.personalagent.domain.speech

import java.util.Locale

/** Compares languages as recognizers and voices write them. */
object SpeechLanguages {
    private data class Key(val language: String, val script: String, val region: String)

    private val traditional = setOf("TW", "HK", "MO")

    private fun key(tag: String): Key {
        val locale = Locale.forLanguageTag(tag.replace('_', '-'))
        val language = if (locale.language == "cmn") "zh" else locale.language
        if (language != "zh") return Key(language, locale.script, locale.country)
        val script = locale.script.ifEmpty { if (locale.country in traditional) "Hant" else "Hans" }
        return Key(language, script, locale.country.ifEmpty { if (script == "Hant") "TW" else "CN" })
    }

    /**
     * The one of [available] that fits [wanted] best: with the same region, else without one, else any of the same
     * language and script.
     */
    fun match(wanted: String, available: List<String>): String? {
        val key = key(wanted)
        val same = available.filter { tag -> key(tag).let { it.language == key.language && it.script == key.script } }
        return same.firstOrNull { key(it).region == key.region }
            ?: same.firstOrNull { key(it).region.isEmpty() }
            ?: same.firstOrNull()
    }

    /** One way to write it, for example `zh-Hans-CN` for `cmn-Hans-CN` and `zh_CN`. */
    fun normal(tag: String): String =
        key(tag).run { listOf(language, script, region).filter(String::isNotEmpty).joinToString("-") }

    fun isSame(a: String, b: String): Boolean = key(a) == key(b)
}

/** Who listens, and in which language. */
sealed interface VoiceChoice {
    data class Listen(val recognizer: Recognizer, val language: String) : VoiceChoice

    /** [recognizer] can do it once it has loaded the language. [other] could do it now. */
    data class Load(val recognizer: Recognizer, val language: String, val loading: Boolean, val other: Listen?) :
        VoiceChoice

    data class NoLanguage(val language: String) : VoiceChoice

    /** The phone has no speech recognition. */
    data object Nobody : VoiceChoice

    /** A recognizer with its languages; null if it does not say. */
    data class Offer(val recognizer: Recognizer, val languages: List<SpeechLanguage>?)

    companion object {
        /**
         * The phone itself comes before the speech app. [chosen] is the language from Settings, [phone] are those of the
         * phone in their order. [refused] are recognizers that said that they do not know the language.
         */
        fun pick(offers: List<Offer>, chosen: String?, phone: List<String>, refused: Set<Recognizer>): VoiceChoice {
            if (offers.isEmpty()) return Nobody
            val wanted = chosen?.let(::listOf) ?: phone.ifEmpty { listOf("en-US") }
            val answers =
                offers.sortedBy { it.recognizer !is Recognizer.OnPhone }
                    .filter { it.recognizer !in refused }.mapNotNull { answer(it, wanted) }
            return when (val first = answers.firstOrNull()) {
                null -> NoLanguage(wanted.first())
                is Load -> first.copy(other = answers.firstNotNullOfOrNull { it as? Listen })
                else -> first
            }
        }

        private fun answer(offer: Offer, wanted: List<String>): VoiceChoice? {
            // One that does not say is tried.
            val languages = offer.languages ?: return Listen(offer.recognizer, wanted.first())
            val tags = languages.map { it.tag }
            val tag = wanted.firstNotNullOfOrNull { SpeechLanguages.match(it, tags) } ?: return null
            val states = languages.filter { it.tag == tag }.map { it.state }
            // A speech app may ask its servers: the user knows that. The phone itself has none.
            val online = SpeechLanguage.State.ONLINE in states && offer.recognizer is Recognizer.SpeechApp
            return when {
                online || SpeechLanguage.State.READY in states -> Listen(offer.recognizer, tag)
                SpeechLanguage.State.LOADING in states -> Load(offer.recognizer, tag, loading = true, other = null)
                SpeechLanguage.State.LOADABLE in states -> Load(offer.recognizer, tag, loading = false, other = null)
                else -> null
            }
        }
    }
}
