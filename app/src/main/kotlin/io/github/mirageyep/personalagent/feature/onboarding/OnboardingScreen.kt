package io.github.mirageyep.personalagent.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.InlineButton
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaSnackbarHost
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.component.lineLimits
import io.github.mirageyep.personalagent.core.designsystem.component.rememberLinkedTextFieldState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.slideBeside
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.feature.backup.BackupViewModel
import io.github.mirageyep.personalagent.feature.backup.restoreFlow
import io.github.mirageyep.personalagent.feature.providers.ModelFormat

data class OnboardingActions(
    val onNext: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onSkip: () -> Unit = {},
    val onRestore: () -> Unit = {},
    val onPrivacy: () -> Unit = {},
    val onPreset: (String) -> Unit = {},
    val onMoreProviders: () -> Unit = {},
    val onProfile: ((UserProfile) -> UserProfile) -> Unit = {}
)

@Composable
fun OnboardingRoute(
    onAddProvider: (presetId: String) -> Unit,
    onOpenProviders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onDone: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
    backups: BackupViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    fun finish() {
        viewModel.finish()
        onDone()
    }
    val restore = restoreFlow(backups, snackbar, onRestored = ::finish)
    BackHandler(enabled = state.step != OnboardingStep.WELCOME) { viewModel.back() }
    OnboardingScreen(
        state = state,
        snackbar = snackbar,
        actions =
            OnboardingActions(
                onNext = { if (state.step == OnboardingStep.ABOUT) finish() else viewModel.next() },
                onBack = { viewModel.back() },
                onSkip = { finish() },
                onRestore = restore,
                onPrivacy = onOpenPrivacy,
                onPreset = onAddProvider,
                onMoreProviders = onOpenProviders,
                onProfile = viewModel::changeProfile
            )
    )
}

/** Three short steps, each of which can be skipped: welcome, connect a model, about you. */
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    actions: OnboardingActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    Surface(modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxSize()) {
                AnimatedContent(
                    targetState = state.step,
                    transitionSpec = { slideBeside(forward = targetState > initialState) },
                    modifier = Modifier.weight(1f),
                    label = "step"
                ) { step ->
                    // Every step starts at the top.
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = Spacing.l)) {
                        Text(
                            stringResource(R.string.onboarding_step, step.ordinal + 1, OnboardingStep.entries.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.l)
                        )
                        when (step) {
                            OnboardingStep.WELCOME -> Welcome(actions)
                            OnboardingStep.CONNECT -> Connect(state, actions)
                            OnboardingStep.ABOUT -> About(state.profile, actions.onProfile)
                        }
                    }
                }
                BottomRow(state, actions)
            }
            PaSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun BottomRow(state: OnboardingUiState, actions: OnboardingActions) {
    val last = state.step == OnboardingStep.ABOUT
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.step == OnboardingStep.WELCOME) {
            InlineButton(onClick = actions.onSkip) { Text(stringResource(R.string.onboarding_skip)) }
        } else {
            InlineButton(onClick = actions.onBack) { Text(stringResource(R.string.action_back)) }
        }
        Box(Modifier.weight(1f))
        // Nothing is connected yet: going on is fine, but is not the main thing to do here.
        val later = state.step == OnboardingStep.CONNECT && state.connected.isEmpty()
        if (later) {
            InlineButton(onClick = actions.onNext, edge = Alignment.End) {
                Text(stringResource(R.string.onboarding_later))
            }
        } else {
            Button(onClick = actions.onNext) {
                Text(stringResource(if (last) R.string.onboarding_start else R.string.onboarding_next))
            }
        }
    }
}

@Composable
private fun Title(text: Int, body: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.displaySmall,
        modifier = Modifier.padding(horizontal = Spacing.l).padding(top = Spacing.s).semantics { heading() }
    )
    Text(
        stringResource(body),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
    )
}

@Composable
private fun Welcome(actions: OnboardingActions) {
    Image(
        painterResource(R.drawable.ic_launcher_foreground),
        contentDescription = null,
        Modifier.offset(x = (-32).dp).size(144.dp)
    )
    Title(R.string.onboarding_welcome_title, R.string.onboarding_welcome_body)
    Column(Modifier.padding(top = Spacing.s)) {
        Point(R.drawable.ic_tune, R.string.onboarding_point_models, R.string.onboarding_point_models_body)
        Point(R.drawable.ic_neurology, R.string.onboarding_point_memory, R.string.onboarding_point_memory_body)
        Point(R.drawable.ic_lock, R.string.onboarding_point_privacy, R.string.onboarding_point_privacy_body)
    }
    InlineButton(onClick = actions.onPrivacy, Modifier.padding(horizontal = Spacing.l)) {
        Text(stringResource(R.string.onboarding_privacy))
    }
    InlineButton(onClick = actions.onRestore, Modifier.padding(horizontal = Spacing.l)) {
        Text(stringResource(R.string.onboarding_restore))
    }
}

@Composable
private fun Point(icon: Int, title: Int, body: Int) {
    ListRow(title = stringResource(title), supporting = stringResource(body), leadingIcon = icon)
}

@Composable
private fun Connect(state: OnboardingUiState, actions: OnboardingActions) {
    Title(R.string.onboarding_connect_title, R.string.onboarding_connect_body)
    if (state.connected.isNotEmpty()) {
        Column(
            Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            StatusPill(Status.Ok, stringResource(R.string.onboarding_added, state.connected.joinToString()))
            Text(
                state.defaultModel?.let { stringResource(R.string.onboarding_default_model, it) }
                    ?: stringResource(R.string.onboarding_no_default),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        SectionHeader(stringResource(R.string.onboarding_add_another), Modifier.padding(horizontal = Spacing.l))
    }
    state.presets.filterNot { it.id.startsWith("custom-") }.forEach { preset ->
        ListRow(
            title = preset.name,
            supporting =
                if (preset.isLocal) stringResource(R.string.onboarding_local) else ModelFormat.host(preset.baseUrl),
            leadingIcon = if (preset.isLocal) R.drawable.ic_lan else R.drawable.ic_dns,
            trailing = { Chevron() },
            onClick = { actions.onPreset(preset.id) }
        )
    }
    ListRow(
        title = stringResource(R.string.onboarding_more),
        supporting = stringResource(R.string.onboarding_more_summary),
        leadingIcon = R.drawable.ic_tune,
        trailing = { Chevron() },
        onClick = actions.onMoreProviders
    )
}

@Composable
private fun About(profile: UserProfile, onChange: ((UserProfile) -> UserProfile) -> Unit) {
    Title(R.string.profile_title, R.string.onboarding_about_body)
    Column(
        Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        Field(R.string.profile_name, profile.preferredName, KeyboardCapitalization.Words) { v ->
            onChange { it.copy(preferredName = v) }
        }
        Field(R.string.profile_pronouns, profile.pronouns, KeyboardCapitalization.None) { v ->
            onChange { it.copy(pronouns = v) }
        }
        Field(R.string.profile_style, profile.responseStyle, KeyboardCapitalization.Sentences, lines = 3) { v ->
            onChange { it.copy(responseStyle = v) }
        }
    }
}

@Composable
private fun Field(
    label: Int,
    value: String?,
    capitalization: KeyboardCapitalization,
    lines: Int = 1,
    onChange: (String?) -> Unit
) {
    OutlinedTextField(
        state = rememberLinkedTextFieldState(value.orEmpty(), { onChange(it.ifEmpty { null }) }),
        label = { Text(stringResource(label)) },
        lineLimits = lineLimits(lines),
        keyboardOptions = KeyboardOptions(capitalization = capitalization),
        modifier = Modifier.fillMaxWidth()
    )
}
