package io.github.mirageyep.personalagent.domain.speech

import java.util.Locale

/** Compares languages as the phone's voices write them. */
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
}
