package io.github.mirageyep.personalagent.feature.voice

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguages
import java.util.Locale

/** Settings → Chat: the switch, who listens, and the language. */
@Composable
fun ColumnScope.VoiceRows(voice: VoiceUi) {
    val state = voice.state
    val none = state.recognizers?.isEmpty() == true
    SwitchRow(
        title = stringResource(R.string.voice_title),
        supporting =
            when (val who = state.listener ?: state.recognizers?.firstOrNull()) {
                null -> if (none) stringResource(R.string.voice_none) else stringResource(R.string.voice_speak_about)
                Recognizer.OnPhone -> stringResource(R.string.voice_on_phone)
                is Recognizer.SpeechApp -> stringResource(R.string.voice_with_app, who.label)
            },
        checked = state.on && !none,
        onChange = voice.onTurn,
        enabled = !none
    )
    if (state.on && !none) {
        ChoiceRow(
            title = stringResource(R.string.voice_language),
            choices = voiceLanguageChoices(state),
            selected = state.chosen?.let { chosen -> state.tagOf(chosen) },
            onSelect = voice.onLanguage
        )
    }
}

/** The recognizer may write the chosen language in another way. */
private fun VoiceState.tagOf(chosen: String): String =
    (languages.phone + languages.others).firstOrNull { SpeechLanguages.isSame(it.tag, chosen) }?.tag ?: chosen

/** "Like your phone" first, then the languages of the phone, then the others by name. */
@Composable
internal fun voiceLanguageChoices(state: VoiceState): List<Choice<String?>> {
    val locale = currentLocale()
    val languages = state.languages
    val phone = languages.phone.firstOrNull()?.tag ?: locale.toLanguageTag()
    val listed = languages.phone + languages.others.sortedByName(locale)
    val chosen = state.chosen?.takeIf { tag -> listed.none { SpeechLanguages.isSame(it.tag, tag) } }
    return listOf(
        Choice<String?>(
            null,
            stringResource(R.string.voice_language_phone, Locale.forLanguageTag(phone).getDisplayLanguage(locale))
        )
    ) + listOfNotNull(chosen).map { Choice(it, languageName(it, locale)) } +
        listed.map { Choice(it.tag, languageName(it.tag, locale), stateText(it.state)) }
}
