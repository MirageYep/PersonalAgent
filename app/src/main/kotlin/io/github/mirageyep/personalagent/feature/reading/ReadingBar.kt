package io.github.mirageyep.personalagent.feature.reading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import java.util.Locale

/** What a screen shows of reading aloud. */
data class ReadingUi(val possible: Boolean = false, val state: SpeakerState = SpeakerState.Quiet) {
    /** The message that is being read. */
    val id get() = (state as? SpeakerState.Reading)?.id
}

/** A slim row above the composer while an answer is read aloud, or why it is not. */
@Composable
fun ReadingBar(state: SpeakerState, onStop: () -> Unit, onVoices: () -> Unit, modifier: Modifier = Modifier) {
    val text =
        when (state) {
            SpeakerState.Quiet -> return

            is SpeakerState.Reading -> stringResource(R.string.read_now)

            is SpeakerState.NoVoice ->
                stringResource(
                    R.string.read_no_voice,
                    languageName(state.language, LocalConfiguration.current.locales[0])
                )

            SpeakerState.Failed -> stringResource(R.string.read_failed)
        }
    val reading = state is SpeakerState.Reading
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        // Buttons that do not fit next to the text go below it.
        FlowRow(
            Modifier.padding(start = Spacing.l, end = Spacing.xs),
            horizontalArrangement = Arrangement.End,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).widthIn(min = if (reading) 0.dp else 200.dp).padding(vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(R.drawable.ic_volume_up),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .padding(horizontal = Spacing.s)
                            // Nobody talks over the voice.
                            .then(if (reading) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                )
            }
            Row {
                if (state is SpeakerState.NoVoice) {
                    TextButton(onClick = onVoices) { Text(stringResource(R.string.read_voices)) }
                }
                TextButton(onClick = onStop) {
                    Text(stringResource(if (reading) R.string.composer_stop else R.string.action_close))
                }
            }
        }
    }
}

/** With the region, such as "English (United Kingdom)". For Chinese the region says enough. */
internal fun languageName(tag: String, locale: Locale): String {
    val language = Locale.forLanguageTag(tag.replace('_', '-'))
    val shown =
        if (language.language in setOf("zh", "cmn") && language.country.isNotEmpty()) {
            Locale.Builder().setLanguage("zh").setRegion(language.country).build()
        } else {
            language
        }
    return shown.getDisplayName(locale).ifEmpty { tag }
}
