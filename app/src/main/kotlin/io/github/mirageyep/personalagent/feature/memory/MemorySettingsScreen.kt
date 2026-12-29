package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.TypedConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.lineLimits
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberTextExport
import io.github.mirageyep.personalagent.core.ui.withCost
import io.github.mirageyep.personalagent.domain.chat.HelperCost
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.UserProfile
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class MemorySettingsActions(
    val onBack: () -> Unit = {},
    val onLearning: (Boolean) -> Unit = {},
    val onAsk: (Boolean) -> Unit = {},
    val onIncognitoDefault: (Boolean) -> Unit = {},
    val onBudget: (Int) -> Unit = {},
    val onTidyWeekly: (Boolean) -> Unit = {},
    val onTidy: () -> Unit = {},
    val onMapAuto: (Boolean) -> Unit = {},
    val onOpenMeaning: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onForget: () -> Unit = {}
)

@Composable
fun MemorySettingsRoute(
    onBack: () -> Unit,
    onOpenMeaning: () -> Unit,
    viewModel: MemorySettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tidying by viewModel.tidying.collectAsStateWithLifecycle()
    val helper by viewModel.helper.collectAsStateWithLifecycle()
    val hasMap by viewModel.hasMap.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val exported = stringResource(R.string.memory_exported)
    val failed = stringResource(R.string.thread_export_failed)
    val forgotten = stringResource(R.string.memory_forgotten)
    val export =
        rememberTextExport("application/json") { ok ->
            scope.launch { snackbar.showSnackbar(if (ok) exported else failed) }
        }
    MemorySettingsScreen(
        settings = state ?: return,
        tidying = tidying,
        helper = helper,
        hasMap = hasMap,
        snackbar = snackbar,
        actions =
            MemorySettingsActions(
                onBack = onBack,
                onLearning = { viewModel.setLearning(it) },
                onAsk = { viewModel.setAsk(it) },
                onIncognitoDefault = { viewModel.setIncognitoDefault(it) },
                onBudget = { viewModel.setBudget(it) },
                onTidyWeekly = { viewModel.setTidyWeekly(it) },
                onTidy = viewModel::tidyUp,
                onMapAuto = { viewModel.setMapAuto(it) },
                onOpenMeaning = onOpenMeaning,
                onExport = { viewModel.export(export) },
                onForget = { viewModel.forgetEverything { scope.launch { snackbar.showSnackbar(forgotten) } } }
            )
    )
}

@Composable
fun MemorySettingsScreen(
    settings: AppSettings,
    actions: MemorySettingsActions,
    modifier: Modifier = Modifier,
    tidying: MemoryTidier.State = MemoryTidier.State.Idle,
    helper: HelperCost? = null,
    hasMap: Boolean = false,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var forgetting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.memory_settings_title), onBack = actions.onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.memory_learning),
                    supporting = stringResource(R.string.memory_learning_summary),
                    checked = settings.memoryEnabled,
                    onChange = actions.onLearning
                )
                SwitchRow(
                    title = stringResource(R.string.memory_ask),
                    supporting = stringResource(R.string.memory_ask_summary),
                    checked = settings.memoryReviewMode == MemoryReviewMode.ASK,
                    onChange = actions.onAsk,
                    enabled = settings.memoryEnabled
                )
                SwitchRow(
                    title = stringResource(R.string.memory_incognito_default),
                    supporting = stringResource(R.string.memory_incognito_default_summary),
                    checked = settings.incognitoDefault,
                    onChange = actions.onIncognitoDefault
                )
            }
            RowGroup {
                if (helper != null) {
                    SwitchRow(
                        title = stringResource(R.string.memory_tidy),
                        supporting =
                            withCost(
                                stringResource(R.string.memory_tidy_about, helper.model),
                                R.string.brief_cost,
                                helper.cost
                            ),
                        checked = settings.memoryTidy,
                        onChange = actions.onTidyWeekly,
                        enabled = settings.memoryEnabled
                    )
                }
                ListRow(
                    title = stringResource(R.string.memory_tidy_now),
                    supporting = tidyingText(tidying),
                    onClick = actions.onTidy.takeIf { tidying != MemoryTidier.State.Running }
                )
                if (hasMap) {
                    SwitchRow(
                        title = stringResource(R.string.life_map_auto),
                        checked = settings.lifeMapAuto,
                        onChange = actions.onMapAuto,
                        enabled = settings.memoryTidy && settings.memoryEnabled
                    )
                }
            }
            RowGroup {
                BudgetRow(settings.memoryBudgetTokens, actions.onBudget)
                ListRow(
                    title = stringResource(R.string.meaning_title),
                    supporting = settings.meaning?.modelId ?: stringResource(R.string.meaning_off),
                    onClick = actions.onOpenMeaning
                )
            }
            RowGroup {
                ListRow(
                    title = stringResource(R.string.memory_export),
                    supporting = stringResource(R.string.memory_export_summary),
                    leadingIcon = R.drawable.ic_download,
                    onClick = actions.onExport
                )
                ListRow(
                    title = stringResource(R.string.memory_forget),
                    supporting = stringResource(R.string.memory_forget_summary),
                    leadingIcon = R.drawable.ic_delete,
                    onClick = { forgetting = true }
                )
            }
        }
    }
    if (forgetting) {
        TypedConfirmDialog(
            title = stringResource(R.string.memory_forget_title),
            text = stringResource(R.string.memory_forget_body),
            word = stringResource(R.string.memory_forget_word),
            confirmLabel = stringResource(R.string.memory_forget),
            onConfirm = {
                forgetting = false
                actions.onForget()
            },
            onDismiss = { forgetting = false }
        )
    }
}

/** What became of "Tidy up now"; null before it was tapped. */
@Composable
private fun tidyingText(state: MemoryTidier.State): String? = when (state) {
    MemoryTidier.State.Idle -> null

    MemoryTidier.State.Running -> stringResource(R.string.memory_tidy_running)

    MemoryTidier.State.Failed -> stringResource(R.string.memory_tidy_failed)

    is MemoryTidier.State.Done -> {
        val changes = pluralStringResource(R.plurals.memory_tidy_done, state.changes, state.changes)
        val waiting = pluralStringResource(R.plurals.memory_tidy_waiting, state.waiting, state.waiting)
        val left = pluralStringResource(R.plurals.memory_tidy_left, state.left, state.left)
        listOfNotNull(
            changes.takeIf { state.changes > 0 },
            waiting.takeIf { state.waiting > 0 },
            stringResource(R.string.memory_tidy_none).takeIf { state.changes + state.waiting == 0 },
            left.takeIf { state.left > 0 }
        ).joinToString(" · ")
    }
}

@Composable
private fun BudgetRow(tokens: Int, onChange: (Int) -> Unit) {
    val range = AppSettings.MEMORY_BUDGET_RANGE
    val slider =
        remember(tokens) { SliderState(tokens.toFloat(), trackRange = range.first.toFloat()..range.last.toFloat()) }
    val label = stringResource(R.string.memory_budget)
    Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.memory_budget_summary, slider.value.roundToInt()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            state = slider,
            onValueChange = { slider.value = (it / BUDGET_STEP).roundToInt() * BUDGET_STEP },
            onValueChangeFinished = { onChange(slider.value.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

private const val BUDGET_STEP = 100f

@Composable
fun ProfileRoute(onBack: () -> Unit, viewModel: ProfileViewModel = hiltViewModel()) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    ProfileScreen(profile ?: return, viewModel::change, onBack)
}

/** "About you": sent with every chat that is not incognito. Saved while typing. */
@Composable
fun ProfileScreen(
    profile: UserProfile,
    onChange: ((UserProfile) -> UserProfile) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    deviceZone: ZoneId = ZoneId.systemDefault()
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.profile_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Text(
                stringResource(R.string.profile_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ProfileField(R.string.profile_name, profile.preferredName) { v ->
                onChange { it.copy(preferredName = v) }
            }
            ProfileField(R.string.profile_pronouns, profile.pronouns) { v -> onChange { it.copy(pronouns = v) } }
            val device = LocalConfiguration.current.locales[0]
            ProfileField(
                R.string.profile_language,
                profile.language,
                hint = stringResource(R.string.profile_language_hint, device.getDisplayLanguage(device))
            ) { v -> onChange { it.copy(language = v) } }
            ProfileField(R.string.profile_location, profile.location) { v -> onChange { it.copy(location = v) } }
            val zone = profile.timeZoneId?.trim().orEmpty()
            // PromptBuilder falls back to the device for anything it cannot read.
            val unknown = zone.isNotEmpty() && PromptBuilder.zone(profile, deviceZone).id != ZoneIds.canonical(zone)
            ProfileField(
                label = R.string.profile_zone,
                value = profile.timeZoneId,
                hint =
                    stringResource(
                        if (unknown) R.string.profile_zone_unknown else R.string.profile_zone_hint,
                        deviceZone.id
                    ),
                isError = unknown,
                capitalization = KeyboardCapitalization.None
            ) { v -> onChange { it.copy(timeZoneId = v) } }
            ProfileField(R.string.profile_occupation, profile.occupation) { v -> onChange { it.copy(occupation = v) } }
            ProfileField(R.string.profile_interests, profile.interests) { v -> onChange { it.copy(interests = v) } }
            ProfileField(
                R.string.profile_style,
                profile.responseStyle,
                hint = stringResource(R.string.profile_style_hint),
                lines = 2
            ) { v -> onChange { it.copy(responseStyle = v) } }
            ProfileField(R.string.profile_else, profile.anythingElse, lines = 3) { v ->
                onChange { it.copy(anythingElse = v) }
            }
        }
    }
}

private object ZoneIds {
    fun canonical(id: String): String? = runCatching { ZoneId.of(id).id }.getOrNull()
}

@Composable
private fun ProfileField(
    label: Int,
    value: String?,
    hint: String? = null,
    lines: Int = 1,
    isError: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    onChange: (String?) -> Unit
) {
    OutlinedTextField(
        state = rememberLinkedTextFieldState(value.orEmpty(), { onChange(it.ifEmpty { null }) }),
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(it) } },
        isError = isError,
        lineLimits = lineLimits(lines),
        keyboardOptions = KeyboardOptions(capitalization = capitalization),
        modifier = Modifier.fillMaxWidth()
    )
}
