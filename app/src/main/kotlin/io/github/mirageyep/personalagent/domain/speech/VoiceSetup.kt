package io.github.mirageyep.personalagent.domain.speech

import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** The languages to choose from: those of the phone in their order, and the others. */
data class VoiceLanguages(val phone: List<SpeechLanguage> = emptyList(), val others: List<SpeechLanguage> = emptyList())

/**
 * Who listens in which language, from what the phone has and the settings say. Remembers what the recognizers answered
 * until Cupcake starts anew. Only for the main thread.
 */
@Singleton
class VoiceSetup
@Inject
constructor(private val input: SpeechInput, private val settings: SettingsRepository) {
    private val known = HashMap<Recognizer, List<SpeechLanguage>?>()
    private val refused = HashSet<VoiceChoice.Listen>()

    suspend fun recognizers(): List<Recognizer> = input.recognizers()

    /** Asks a recognizer for its languages only if those before it do not settle the matter. */
    suspend fun choice(): VoiceChoice {
        val recognizers = recognizers()
        val chosen = settings.settings.first().voiceLanguage
        val offers = ArrayList<VoiceChoice.Offer>()
        var choice: VoiceChoice = VoiceChoice.Nobody
        for (recognizer in recognizers) {
            offers += VoiceChoice.Offer(recognizer, languages(recognizer))
            choice = pick(offers, chosen)
            if (choice is VoiceChoice.Listen) break
        }
        // What is loading or can be loaded may be there the next time.
        if (choice is VoiceChoice.Load) known -= choice.recognizer
        return choice
    }

    private fun pick(offers: List<VoiceChoice.Offer>, chosen: String?): VoiceChoice {
        val out = HashSet<Recognizer>()
        while (true) {
            val choice = VoiceChoice.pick(offers, chosen, input.phoneLanguages(), out)
            val listen = choice as? VoiceChoice.Listen ?: (choice as? VoiceChoice.Load)?.other
            if (listen == null || listen !in refused) return choice
            out += listen.recognizer
        }
    }

    private suspend fun languages(recognizer: Recognizer): List<SpeechLanguage>? {
        if (recognizer !in known) known[recognizer] = input.languages(recognizer)
        return known[recognizer]
    }

    /** The recognizer said that it does not know the language, whatever it said before. */
    fun refuse(listen: VoiceChoice.Listen) {
        refused += listen
        known -= listen.recognizer
    }

    suspend fun load(recognizer: Recognizer, language: String): Boolean {
        known -= recognizer
        refused -= VoiceChoice.Listen(recognizer, language)
        return input.load(recognizer, language)
    }

    /** [ask]: also those recognizers that were not asked yet. Never while one of them listens. */
    suspend fun languages(ask: Boolean): VoiceLanguages {
        val recognizers = recognizers()
        val answers = recognizers.map { if (ask) languages(it) else known[it] }
        val phone = input.phoneLanguages().ifEmpty { listOf(ENGLISH) }
        // One that does not say may have any.
        if (answers.all { it == null }) {
            fun ready(tag: String) = SpeechLanguage(tag, SpeechLanguage.State.READY)
            val others = listOf(ENGLISH, CHINESE).filter { tag -> phone.none { SpeechLanguages.isSame(it, tag) } }
            return VoiceLanguages(phone.map(::ready), others.map(::ready))
        }
        val all =
            answers.filterNotNull().flatten().sortedBy { it.state }.distinctBy { SpeechLanguages.normal(it.tag) }
        val tags = all.map { it.tag }
        val first =
            phone.mapNotNull { tag -> SpeechLanguages.match(tag, tags)?.let { m -> all.first { it.tag == m } } }
                .distinct()
        return VoiceLanguages(first, all - first.toSet())
    }

    companion object {
        private const val ENGLISH = "en-US"
        private const val CHINESE = "zh-CN"

        /** The consent for an app belongs to that app. */
        fun allows(settings: AppSettings, recognizer: Recognizer): Boolean = settings.voiceInput &&
            (recognizer !is Recognizer.SpeechApp || recognizer.packageName == settings.voiceService)
    }
}
