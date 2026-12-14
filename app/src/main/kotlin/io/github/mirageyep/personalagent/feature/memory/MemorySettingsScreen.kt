package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberTextExport
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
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
    val onExport: () -> Unit = {},
    val onForget: () -> Unit = {}
)

@Composable
fun MemorySettingsRoute(onBack: () -> Unit, viewModel: MemorySettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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
        snackbar = snackbar,
        actions =
            MemorySettingsActions(
                onBack = onBack,
                onLearning = { viewModel.setLearning(it) },
                onAsk = { viewModel.setAsk(it) },
                onIncognitoDefault = { viewModel.setIncognitoDefault(it) },
                onBudget = { viewModel.setBudget(it) },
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
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var forgetting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.memory_settings_title), onBack = actions.onBack) }
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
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
            BudgetRow(settings.memoryBudgetTokens, actions.onBudget)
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
    if (forgetting) {
        ForgetDialog(
            onConfirm = {
                forgetting = false
                actions.onForget()
            },
            onDismiss = { forgetting = false }
        )
    }
}

@Composable
private fun BudgetRow(tokens: Int, onChange: (Int) -> Unit) {
    val range = AppSettings.MEMORY_BUDGET_RANGE
    val slider =
        remember(tokens) { SliderState(tokens.toFloat(), trackRange = range.first.toFloat()..range.last.toFloat()) }
    val label = stringResource(R.string.memory_budget)
    Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)) {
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

/** Deleting everything needs a typed word, so it cannot happen with two quick taps. */
@Composable
private fun ForgetDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val word = stringResource(R.string.memory_forget_word)
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_forget_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                Text(stringResource(R.string.memory_forget_body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.memory_forget_type, word)) }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = typed.trim().equals(word, ignoreCase = true),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(stringResource(R.string.memory_forget)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
fun ProfileRoute(onBack: () -> Unit, viewModel: ProfileViewModel = hiltViewModel()) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    ProfileScreen(profile ?: return, viewModel::change, onBack)
}

/** "About you": sent with every chat that is not incognito. Saved while typing. */
@Composable
fun ProfileScreen(
    profile: UserProfile,
    onChange: (UserProfile) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    deviceZone: ZoneId = ZoneId.systemDefault()
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.profile_title), onBack = onBack) }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screenCompact)
                .padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Text(
                stringResource(R.string.profile_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ProfileField(R.string.profile_name, profile.preferredName) { onChange(profile.copy(preferredName = it)) }
            ProfileField(R.string.profile_pronouns, profile.pronouns) { onChange(profile.copy(pronouns = it)) }
            ProfileField(R.string.profile_location, profile.location) { onChange(profile.copy(location = it)) }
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
            ) { onChange(profile.copy(timeZoneId = it)) }
            ProfileField(R.string.profile_occupation, profile.occupation) { onChange(profile.copy(occupation = it)) }
            ProfileField(R.string.profile_interests, profile.interests) { onChange(profile.copy(interests = it)) }
            ProfileField(
                R.string.profile_style,
                profile.responseStyle,
                hint = stringResource(R.string.profile_style_hint),
                lines = 2
            ) { onChange(profile.copy(responseStyle = it)) }
            ProfileField(R.string.profile_else, profile.anythingElse, lines = 3) {
                onChange(profile.copy(anythingElse = it))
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
        value = value.orEmpty(),
        onValueChange = { onChange(it.ifEmpty { null }) },
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(it) } },
        isError = isError,
        singleLine = lines == 1,
        minLines = lines,
        keyboardOptions = KeyboardOptions(capitalization = capitalization),
        modifier = Modifier.fillMaxWidth()
    )
}
