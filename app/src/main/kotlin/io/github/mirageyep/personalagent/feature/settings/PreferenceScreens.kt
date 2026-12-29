package io.github.mirageyep.personalagent.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SegmentedChoice
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.MessageTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.feature.switcher.effortChoices
import io.github.mirageyep.personalagent.feature.voice.VoiceRows
import io.github.mirageyep.personalagent.feature.voice.VoiceUi
import io.github.mirageyep.personalagent.feature.voice.VoiceViewModel
import io.github.mirageyep.personalagent.feature.voice.rememberVoice
import kotlin.math.roundToInt

/** How a settings screen changes the settings. */
typealias SettingsEdit = ((AppSettings) -> AppSettings) -> Unit

@Composable
fun AppearanceRoute(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    AppearanceScreen(settings ?: return, { viewModel.edit(it) }, onBack)
}

@Composable
fun AppearanceScreen(settings: AppSettings, onEdit: SettingsEdit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.appearance_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                Column(
                    Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s)
                ) {
                    Text(stringResource(R.string.appearance_theme), style = MaterialTheme.typography.bodyLarge)
                    SegmentedChoice(
                        ThemeMode.entries.map { it to stringResource(it.labelRes()) },
                        selected = settings.themeMode,
                        onSelect = { mode -> onEdit { it.copy(themeMode = mode) } }
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.appearance_wallpaper),
                    supporting = stringResource(R.string.appearance_wallpaper_summary),
                    checked = settings.dynamicColor,
                    onChange = { on -> onEdit { it.copy(dynamicColor = on) } }
                )
            }
            RowGroup { TextSizeRow(settings.textScale) { scale -> onEdit { it.copy(textScale = scale) } } }
        }
    }
}

@Composable
private fun TextSizeRow(scale: Float, onChange: (Float) -> Unit) {
    val range = AppSettings.TEXT_SCALE_RANGE
    val slider =
        remember(scale) {
            SliderState(scale * 100, trackRange = range.start * 100..range.endInclusive * 100)
        }
    val label = stringResource(R.string.appearance_text_size)
    val percent = stringResource(R.string.appearance_text_size_value, slider.value.roundToInt())
    Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(
            percent,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            state = slider,
            onValueChange = { slider.value = (it / TEXT_STEP).roundToInt() * TEXT_STEP },
            onValueChangeFinished = { onChange(slider.value.roundToInt() / 100f) },
            modifier =
                Modifier.semantics {
                    contentDescription = label
                    stateDescription = percent
                }
        )
        val style = MessageTextStyle
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.s).heightIn(min = 72.dp)
        ) {
            Text(
                stringResource(R.string.appearance_text_sample),
                style =
                    style.copy(
                        fontSize = style.fontSize * (slider.value / 100),
                        lineHeight = style.lineHeight * (slider.value / 100)
                    ),
                modifier = Modifier.padding(Spacing.l)
            )
        }
    }
}

private const val TEXT_STEP = 5f

private fun ThemeMode.labelRes() = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
fun ChatSettingsRoute(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    voice: VoiceViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val levels by viewModel.levels.collectAsStateWithLifecycle()
    LifecycleResumeEffect(voice) {
        voice.look()
        onPauseOrDispose {}
    }
    ChatSettingsScreen(
        settings ?: return,
        { viewModel.edit(it) },
        onBack,
        voice = rememberVoice(voice),
        levels = levels
    )
}

@Composable
fun ChatSettingsScreen(
    settings: AppSettings,
    onEdit: SettingsEdit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    voice: VoiceUi = VoiceUi(),
    levels: List<ReasoningEffort> = ReasoningEffort.COMMON
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.chat_settings_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.chat_settings_enter),
                    supporting = stringResource(R.string.chat_settings_enter_summary),
                    checked = settings.enterToSend,
                    onChange = { on -> onEdit { it.copy(enterToSend = on) } }
                )
                VoiceRows(voice)
                SwitchRow(
                    title = stringResource(R.string.chat_settings_thinking),
                    supporting = stringResource(R.string.chat_settings_thinking_summary),
                    checked = settings.showThinking,
                    onChange = { on -> onEdit { it.copy(showThinking = on) } }
                )
                SwitchRow(
                    title = stringResource(R.string.chat_settings_usage),
                    supporting = stringResource(R.string.chat_settings_usage_summary),
                    checked = settings.showUsage,
                    onChange = { on -> onEdit { it.copy(showUsage = on) } }
                )
                ChoiceRow(
                    title = stringResource(R.string.chat_settings_effort),
                    choices = effortChoices(stringResource(R.string.effort_default), levels),
                    selected = settings.defaultEffort,
                    onSelect = { effort -> onEdit { it.copy(defaultEffort = effort) } },
                    about = stringResource(R.string.chat_settings_effort_summary)
                )
                ChoiceRow(
                    title = stringResource(R.string.chat_settings_cache),
                    choices = promptCacheChoices(),
                    selected = settings.promptCache,
                    onSelect = { mode -> onEdit { it.copy(promptCache = mode) } },
                    about = stringResource(R.string.chat_settings_cache_summary)
                )
            }
        }
    }
}

/** Settings → Chat → Prompt caching (PLAN §9.4.11). */
@Composable
internal fun promptCacheChoices(): List<Choice<PromptCacheMode>> = listOf(
    Choice(
        PromptCacheMode.ONE_HOUR,
        stringResource(R.string.chat_settings_cache_hour),
        stringResource(R.string.chat_settings_cache_hour_summary)
    ),
    Choice(
        PromptCacheMode.FIVE_MINUTES,
        stringResource(R.string.chat_settings_cache_minutes),
        stringResource(R.string.chat_settings_cache_minutes_summary)
    ),
    Choice(
        PromptCacheMode.OFF,
        stringResource(R.string.chat_settings_cache_off),
        stringResource(R.string.chat_settings_cache_off_summary)
    )
)
