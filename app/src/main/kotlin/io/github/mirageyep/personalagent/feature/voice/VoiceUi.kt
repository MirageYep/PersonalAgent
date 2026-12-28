package io.github.mirageyep.personalagent.feature.voice

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleChoice
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleMenu
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.LocalReduceMotion
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mayUseMicrophone
import io.github.mirageyep.personalagent.core.ui.openAppSettings
import io.github.mirageyep.personalagent.core.ui.rememberMicrophoneRequest
import io.github.mirageyep.personalagent.domain.speech.Dictation
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import java.util.Locale
import kotlinx.coroutines.delay

/** What a screen shows of speaking, and what it can ask for. The defaults show nothing. */
class VoiceUi(
    val state: VoiceState = VoiceState(),
    /** Read only while drawing: it changes many times a second. */
    val level: () -> Float = { 0f },
    val onSpeak: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onShowLanguages: () -> Unit = {},
    val onHideLanguages: () -> Unit = {},
    val onLanguage: (String?) -> Unit = {},
    val onHeardTaken: () -> Unit = {},
    val onCloseProblem: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onLoad: () -> Unit = {},
    val onUseOther: () -> Unit = {},
    /** The switch in the settings. */
    val onTurn: (Boolean) -> Unit = {}
)

/** Connects a screen with [viewModel]: the sheet, Android's question, and the end when the screen goes away. */
@Composable
fun rememberVoice(viewModel: VoiceViewModel): VoiceUi {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val level = viewModel.level.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask =
        rememberMicrophoneRequest {
            asked = false
            viewModel.onPermission(it)
        }
    LaunchedEffect(state.asksPermission) {
        if (!state.asksPermission) {
            asked = false
        } else if (!asked) {
            // After a rotation Android's question is still there.
            asked = true
            ask()
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        if (context.mayUseMicrophone()) viewModel.onPermissionThere()
        onPauseOrDispose {}
    }
    LifecycleStartEffect(viewModel) {
        onStopOrDispose { if (activity?.isChangingConfigurations != true) viewModel.stop() }
    }
    state.consent?.let { recognizer ->
        var agreed by rememberSaveable { mutableStateOf(false) }
        CupcakeSheet(onDismiss = { viewModel.onConsent(agreed) }) { close ->
            VoiceSheetContent(
                recognizer,
                onTurnOn = {
                    agreed = true
                    close()
                },
                onCancel = close
            )
        }
    }
    return VoiceUi(
        state = state,
        level = { level.value },
        onSpeak = viewModel::speak,
        onCancel = viewModel::cancel,
        onShowLanguages = viewModel::showLanguages,
        onHideLanguages = viewModel::hideLanguages,
        onLanguage = viewModel::setLanguage,
        onHeardTaken = viewModel::onHeardTaken,
        onCloseProblem = viewModel::closeProblem,
        onOpenSettings = context::openAppSettings,
        onLoad = viewModel::load,
        onUseOther = viewModel::useOther,
        onTurn = { if (it) viewModel.turnOn() else viewModel.turnOff() }
    )
}

/** Before the first time: who listens, and what they get. */
@Composable
fun VoiceSheetContent(recognizer: Recognizer, onTurnOn: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl)) {
        SheetTitle(
            stringResource(R.string.voice_title),
            supporting =
                when (recognizer) {
                    Recognizer.OnPhone -> stringResource(R.string.voice_about_phone)
                    is Recognizer.SpeechApp -> stringResource(R.string.voice_about_app, recognizer.label)
                }
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End)
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            Button(onClick = onTurnOn) { Text(stringResource(R.string.voice_turn_on)) }
        }
    }
}

/**
 * The microphone between the plus and Send. It is always called the same, because TalkBack would read a new name aloud
 * into the microphone.
 */
@Composable
fun VoiceButton(voice: VoiceUi, modifier: Modifier = Modifier) {
    val active = voice.state.active
    val finish = stringResource(R.string.voice_finish)
    IconButton(
        onClick = voice.onSpeak,
        modifier = if (active) modifier.semantics { onClick(label = finish, action = null) } else modifier
    ) {
        Icon(
            painterResource(if (active) R.drawable.ic_check else R.drawable.ic_mic),
            contentDescription = stringResource(R.string.voice_speak),
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Inside the composer, above the text: what is being heard, or why nothing is. */
@Composable
fun VoiceHeader(voice: VoiceUi, draft: TextFieldState) {
    VoiceEffects(voice, draft)
    if (voice.state.active) {
        ListeningStrip(voice)
    } else {
        voice.state.problem?.let { VoiceLine(it, voice) }
    }
}

@Composable
private fun ListeningStrip(voice: VoiceUi) {
    val state = voice.state
    // In line with the text field, and clear of the round corner.
    Column(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xs, top = Spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelDot(voice.level.takeIf { state.phase == VoicePhase.LISTENING } ?: { 0f })
            FlowRow(
                Modifier.weight(1f).padding(start = Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(
                        if (state.phase == VoicePhase.LISTENING) R.string.voice_listening else R.string.voice_starting
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.language?.let { LanguageChip(it, voice) }
            }
            CloseButton(R.string.action_cancel, voice.onCancel)
        }
        if (state.partial.isNotEmpty()) {
            Text(
                state.partial,
                style = MaterialTheme.typography.bodyLarge,
                // The newest words count.
                maxLines = 3,
                overflow = TextOverflow.StartEllipsis,
                modifier = Modifier.padding(end = Spacing.l, bottom = Spacing.xs)
            )
        }
    }
}

/** Follows the voice, so that people see that they are heard. */
@Composable
private fun LevelDot(level: () -> Float) {
    val still = LocalReduceMotion.current
    Box(
        Modifier
            .size(12.dp)
            .graphicsLayer {
                val scale = if (still) 0.8f else 0.6f + 0.4f * level()
                scaleX = scale
                scaleY = scale
            }
            .background(MaterialTheme.colorScheme.primary, CircleShape)
    )
}

@Composable
private fun LanguageChip(tag: String, voice: VoiceUi) {
    var open by rememberSaveable { mutableStateOf(false) }
    val locale = currentLocale()
    Box {
        TextButton(
            onClick = {
                voice.onShowLanguages()
                open = true
            }
        ) {
            Text(Locale.forLanguageTag(tag).getDisplayLanguage(locale), maxLines = 1)
            Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(18.dp))
        }
        BubbleMenu(
            open,
            {
                open = false
                voice.onHideLanguages()
            }
        ) {
            val languages = voice.state.languages
            (languages.phone + languages.others.sortedByName(locale)).forEach { language ->
                BubbleChoice(
                    languageName(language.tag, locale),
                    selected = language.tag == tag,
                    onClick = {
                        open = false
                        if (language.tag != tag) voice.onLanguage(language.tag) else voice.onHideLanguages()
                    },
                    supporting = stateText(language.state)
                )
            }
        }
    }
}

@Composable
private fun CloseButton(label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_close),
            contentDescription = stringResource(label),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Why nothing is heard, with what helps. */
@Composable
private fun VoiceLine(problem: VoiceProblem, voice: VoiceUi) {
    val locale = currentLocale()
    val text =
        when (problem) {
            VoiceProblem.NothingHeard -> stringResource(R.string.voice_nothing)

            is VoiceProblem.Permission -> stringResource(R.string.voice_permission)

            is VoiceProblem.Language ->
                stringResource(
                    if (problem.loading) R.string.voice_loading else R.string.voice_no_language,
                    languageName(problem.tag, locale)
                )

            VoiceProblem.Unreachable -> stringResource(R.string.voice_unreachable)

            VoiceProblem.Busy -> stringResource(R.string.voice_busy)

            VoiceProblem.Stopped -> stringResource(R.string.voice_stopped)
        }
    Column(Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xs, top = Spacing.s)) {
        Row {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(top = Spacing.m)
            )
            CloseButton(R.string.action_close, voice.onCloseProblem)
        }
        FlowRow(Modifier.padding(end = Spacing.l), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            when (problem) {
                is VoiceProblem.Permission ->
                    if (problem.blocked) {
                        LineAction(stringResource(R.string.termux_app_settings), voice.onOpenSettings)
                    } else {
                        LineAction(stringResource(R.string.voice_allow), voice.onSpeak)
                    }

                is VoiceProblem.Language -> {
                    if (problem.loader != null && !problem.loading) {
                        LineAction(stringResource(R.string.voice_load), voice.onLoad)
                    }
                    if (problem.loading) LineAction(stringResource(R.string.chat_retry), voice.onSpeak)
                    (problem.other?.recognizer as? Recognizer.SpeechApp)?.let {
                        LineAction(stringResource(R.string.voice_use_app, it.label), voice.onUseOther)
                    }
                }

                else -> LineAction(stringResource(R.string.chat_retry), voice.onSpeak)
            }
        }
    }
}

@Composable
private fun LineAction(label: String, onClick: () -> Unit) = TextButton(onClick = onClick) { Text(label) }

/** Puts what was heard where the cursor is, says so once, and lets the phone vibrate. */
@Composable
private fun VoiceEffects(voice: VoiceUi, draft: TextFieldState) {
    val state = voice.state
    val haptics = LocalHapticFeedback.current
    val taken by rememberUpdatedState(voice.onHeardTaken)
    var added by remember { mutableStateOf("") }
    LaunchedEffect(state.heard) {
        val text = state.heard ?: return@LaunchedEffect
        draft.insert(text)
        added = text
        taken()
    }
    var before by remember { mutableStateOf(state.phase) }
    LaunchedEffect(state.phase) {
        if (state.phase == VoicePhase.LISTENING) {
            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
        } else if (state.phase == VoicePhase.IDLE && before != VoicePhase.IDLE) {
            haptics.performHapticFeedback(
                if (state.problem == null) HapticFeedbackType.ToggleOff else HapticFeedbackType.Reject
            )
        }
        if (state.active) added = ""
        before = state.phase
    }
    // It is for the moment, and not something to find on the page later.
    LaunchedEffect(added, state.active) {
        delay(ANNOUNCEMENT_MS)
        added = ""
    }
    // Only when the microphone is closed, or it would hear TalkBack.
    if (added.isNotEmpty() && !state.active) {
        val announcement = stringResource(R.string.voice_added, added)
        Box(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = announcement
            }
        )
    }
}

/** At the cursor, or in place of what is selected. */
internal fun TextFieldState.insert(spoken: String) = edit {
    val from = selection.min
    val to = selection.max
    val all = asCharSequence().toString()
    val text = Dictation.join(all.substring(0, from), spoken, all.substring(to))
    replace(from, to, text)
    placeCursorBeforeCharAt(from + text.length)
}

@Composable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/**
 * With the region, such as "English (United Kingdom)". For Chinese the region says enough, while recognizers also write
 * the script and call it "cmn".
 */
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

private const val ANNOUNCEMENT_MS = 5_000L

internal fun List<SpeechLanguage>.sortedByName(locale: Locale) = sortedBy { languageName(it.tag, locale) }

@Composable
internal fun stateText(state: SpeechLanguage.State): String? = when (state) {
    SpeechLanguage.State.READY -> null
    SpeechLanguage.State.LOADING, SpeechLanguage.State.LOADABLE -> stringResource(R.string.voice_language_loadable)
    SpeechLanguage.State.ONLINE -> stringResource(R.string.voice_language_online)
}
