package io.github.mirageyep.personalagent.feature.lock

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.lock.LockRule
import io.github.mirageyep.personalagent.domain.model.AppSettings

/** Everything the page can ask for. */
class AppLockActions(
    val onBack: () -> Unit = {},
    val onLock: (Boolean) -> Unit = {},
    val onAfter: (Int) -> Unit = {},
    val onHideDetails: (Boolean) -> Unit = {},
    val onOpenSystem: () -> Unit = {},
    val onDismissSystem: () -> Unit = {}
)

@Composable
fun AppLockRoute(onBack: () -> Unit, viewModel: LockViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val activity = LocalActivity.current ?: return
    val promptOn = stringResource(R.string.lock_prompt_on)
    val promptOff = stringResource(R.string.lock_prompt_off)
    AppLockScreen(
        settings ?: return,
        state,
        AppLockActions(
            onBack = onBack,
            onLock = { viewModel.setOn(it, activity, if (it) promptOn else promptOff) },
            onAfter = { viewModel.setAfter(it) },
            onHideDetails = { viewModel.setHideDetails(it) },
            onOpenSystem = {
                viewModel.dismissScreenLock()
                activity.openScreenLockSettings()
            },
            onDismissSystem = viewModel::dismissScreenLock
        )
    )
}

private fun Activity.openScreenLockSettings() {
    val enroll =
        Intent(Settings.ACTION_BIOMETRIC_ENROLL)
            .putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, Authenticators.DEVICE_CREDENTIAL)
    try {
        startActivity(enroll)
    } catch (e: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    }
}

/** The app lock (PLAN §9.6.2). */
@Composable
fun AppLockScreen(
    settings: AppSettings,
    state: LockUiState,
    actions: AppLockActions,
    modifier: Modifier = Modifier,
    /** Android 12 can hide the picture in Recents only by blocking screenshots too. */
    blocksScreenshots: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.lock_title), onBack = actions.onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            About(stringResource(R.string.lock_about))
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.lock_switch),
                    checked = settings.appLock,
                    onChange = actions.onLock
                )
                if (settings.appLock) {
                    ChoiceRow(
                        title = stringResource(R.string.lock_after),
                        choices = LockRule.AFTER_MINUTES.map { Choice(it, afterText(it)) },
                        selected = settings.appLockAfter,
                        onSelect = actions.onAfter
                    )
                    SwitchRow(
                        title = stringResource(R.string.lock_notifications),
                        supporting = stringResource(R.string.lock_notifications_about),
                        checked = settings.lockNotifications,
                        onChange = actions.onHideDetails
                    )
                }
            }
            state.problem?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier =
                        Modifier.padding(horizontal = Spacing.l).semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (settings.appLock && blocksScreenshots) About(stringResource(R.string.lock_android12))
        }
    }
    if (state.needsScreenLock) {
        AlertDialog(
            onDismissRequest = actions.onDismissSystem,
            title = { Text(stringResource(R.string.lock_none_title)) },
            text = { Text(stringResource(R.string.lock_none_body)) },
            confirmButton = {
                TextButton(onClick = actions.onOpenSystem) { Text(stringResource(R.string.lock_none_open)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissSystem) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun About(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = Spacing.l)
)

@Composable
private fun afterText(minutes: Int): String = if (minutes ==
    0
) {
    stringResource(R.string.lock_after_now)
} else {
    pluralStringResource(R.plurals.lock_after_minutes, minutes, minutes)
}
