package io.github.mirageyep.personalagent.feature.tools

import android.content.ClipData
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.openAppSettings
import io.github.mirageyep.personalagent.core.ui.openTermux
import io.github.mirageyep.personalagent.core.ui.rememberTermuxPermissionRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ProbeResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import java.util.Locale
import kotlinx.coroutines.launch

/** Everything the setup screen can do; the route turns these into intents. */
class TermuxSetupActions(
    val onBack: () -> Unit = {},
    val onOpenLink: (String) -> Unit = {},
    val onOpenTermux: () -> Unit = {},
    val onAllow: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onCopy: (String) -> Unit = {},
    val onTest: () -> Unit = {}
)

const val FDROID_URL = "https://f-droid.org/packages/com.termux/"
const val GITHUB_URL = "https://github.com/termux/termux-app/releases"

@Composable
fun TermuxSetupRoute(onBack: () -> Unit, viewModel: TermuxSetupViewModel = hiltViewModel()) {
    val termux by viewModel.termux.collectAsStateWithLifecycle()
    val probe by viewModel.probe.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // The user leaves the app to install, open Termux or grant; every step is checked again on return.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val allow =
        rememberTermuxPermissionRequest { granted -> if (granted) viewModel.refresh() else context.openAppSettings() }
    TermuxSetupScreen(
        termux = termux,
        probe = probe,
        packageName = context.packageName,
        actions =
            TermuxSetupActions(
                onBack = onBack,
                onOpenLink = { runCatching { uri.openUri(it) } },
                onOpenTermux = { context.openTermux() },
                onAllow = allow,
                onOpenAppSettings = { context.openAppSettings() },
                onCopy = { text ->
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Cupcake", text))) }
                },
                onTest = viewModel::test
            )
    )
}

/** Five numbered steps, each with its state, then tips (PLAN §9.2.1). */
@Composable
fun TermuxSetupScreen(
    termux: ShellStatus?,
    probe: ProbeState,
    packageName: String,
    actions: TermuxSetupActions,
    modifier: Modifier = Modifier
) {
    val readiness = termux?.readiness
    val installed = readiness != null && readiness != ShellReadiness.NOT_INSTALLED
    val usable = installed && readiness != ShellReadiness.UNSUPPORTED_BUILD && readiness != ShellReadiness.TOO_OLD
    val allowed = usable && readiness != ShellReadiness.NEEDS_PERMISSION
    val result = (probe as? ProbeState.Done)?.result
    val ready = result is ProbeResult.Ready
    val failure = (result as? ProbeResult.Failed)?.failure
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.tools_action_setup), onBack = actions.onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Text(
                stringResource(R.string.termux_setup_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.xs)
            )
            Step(
                1,
                stringResource(R.string.termux_step_install),
                state = if (usable) {
                    StepState.DONE
                } else if (installed) {
                    StepState.CHECK
                } else {
                    StepState.TODO
                }
            ) {
                when (readiness) {
                    ShellReadiness.UNSUPPORTED_BUILD -> Note(stringResource(R.string.termux_step_install_play))
                    ShellReadiness.TOO_OLD -> Note(stringResource(R.string.termux_step_install_old))
                    else -> Unit
                }
                if (!usable) {
                    Buttons {
                        OutlinedButton(onClick = {
                            actions.onOpenLink(FDROID_URL)
                        }) { Text(stringResource(R.string.termux_fdroid)) }
                        OutlinedButton(onClick = {
                            actions.onOpenLink(GITHUB_URL)
                        }) { Text(stringResource(R.string.termux_github)) }
                    }
                }
            }
            Step(
                2,
                stringResource(R.string.termux_step_open),
                state = if (ready) {
                    StepState.DONE
                } else if (failure ==
                    ShellFailure.NOT_SET_UP
                ) {
                    StepState.CHECK
                } else {
                    StepState.TODO
                }
            ) {
                Note(stringResource(R.string.termux_step_open_summary))
                if (installed &&
                    !ready
                ) {
                    Buttons {
                        OutlinedButton(onClick = actions.onOpenTermux) {
                            Text(stringResource(R.string.termux_open))
                        }
                    }
                }
            }
            Step(
                3,
                stringResource(R.string.termux_step_allow),
                state = if (allowed) {
                    StepState.DONE
                } else if (failure ==
                    ShellFailure.NEEDS_PERMISSION
                ) {
                    StepState.CHECK
                } else {
                    StepState.TODO
                }
            ) {
                if (!allowed) {
                    Note(stringResource(R.string.termux_step_allow_summary))
                    Buttons {
                        OutlinedButton(onClick = actions.onAllow, enabled = usable) {
                            Text(stringResource(R.string.tool_allow))
                        }
                        OutlinedButton(onClick = actions.onOpenAppSettings) {
                            Text(stringResource(R.string.termux_app_settings))
                        }
                    }
                    Note(stringResource(R.string.termux_tip_adb, packageName))
                }
            }
            val command = stringResource(R.string.termux_external_command)
            Step(
                4,
                stringResource(R.string.termux_step_external),
                state = if (ready) {
                    StepState.DONE
                } else if (failure ==
                    ShellFailure.EXTERNAL_APPS_OFF
                ) {
                    StepState.CHECK
                } else {
                    StepState.TODO
                }
            ) {
                Note(stringResource(R.string.termux_step_external_summary))
                CommandBlock(command, actions.onCopy)
            }
            Step(
                5,
                stringResource(R.string.termux_step_test),
                state = if (ready) {
                    StepState.DONE
                } else if (failure !=
                    null
                ) {
                    StepState.CHECK
                } else {
                    StepState.TODO
                }
            ) {
                ProbeText(probe)
                Buttons {
                    OutlinedButton(onClick = actions.onTest, enabled = allowed && probe != ProbeState.Running) {
                        Text(
                            stringResource(
                                if (probe ==
                                    ProbeState.Running
                                ) {
                                    R.string.termux_testing
                                } else {
                                    R.string.termux_test
                                }
                            )
                        )
                    }
                }
            }
            RowGroup(title = stringResource(R.string.termux_tips)) {
                Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Note(stringResource(R.string.termux_tip_packages))
                    CommandBlock(stringResource(R.string.termux_packages_command), actions.onCopy)
                    Note(stringResource(R.string.termux_tip_battery))
                    Note(stringResource(R.string.termux_tip_notification))
                }
            }
        }
    }
}

private enum class StepState { DONE, TODO, CHECK }

@Composable
private fun Step(number: Int, title: String, state: StepState, content: @Composable () -> Unit) {
    RowGroup {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    "$number.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                when (state) {
                    StepState.DONE -> StatusPill(Status.Ok, stringResource(R.string.termux_state_done))
                    StepState.TODO -> StatusPill(Status.Neutral, stringResource(R.string.termux_state_todo))
                    StepState.CHECK -> StatusPill(Status.Warning, stringResource(R.string.termux_state_check))
                }
            }
            content()
        }
    }
}

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Buttons(content: @Composable () -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    verticalArrangement = Arrangement.spacedBy(Spacing.xs)
) {
    content()
}

@Composable
private fun CommandBlock(command: String, onCopy: (String) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(command, style = CodeTextStyle, softWrap = false, modifier = Modifier.padding(Spacing.m))
                }
            }
            IconButton(onClick = { onCopy(command) }) {
                Icon(
                    painterResource(R.drawable.ic_content_copy),
                    contentDescription = stringResource(R.string.termux_copy),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ProbeText(probe: ProbeState) {
    val result = (probe as? ProbeState.Done)?.result ?: return
    val yes = stringResource(R.string.termux_yes)
    val no = stringResource(R.string.termux_no)
    val (status, text) =
        when (result) {
            is ProbeResult.Ready ->
                Status.Ok to stringResource(
                    R.string.termux_test_ok,
                    String.format(Locale.ROOT, "%.1f s", result.ms / 1000.0),
                    result.bash,
                    if (result.python) yes else no,
                    if (result.git) yes else no
                )

            is ProbeResult.Failed ->
                Status.Error to stringResource(
                    when (result.failure) {
                        ShellFailure.NEEDS_PERMISSION -> R.string.termux_fail_permission
                        ShellFailure.EXTERNAL_APPS_OFF -> R.string.termux_fail_external
                        ShellFailure.NOT_SET_UP -> R.string.termux_fail_setup
                        ShellFailure.NO_ANSWER -> R.string.termux_fail_no_answer
                        ShellFailure.START_FAILED -> R.string.termux_fail_start
                        ShellFailure.REJECTED -> R.string.termux_fail_rejected
                    }
                )
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
        StatusPill(
            status,
            if (status ==
                Status.Ok
            ) {
                stringResource(R.string.termux_state_done)
            } else {
                stringResource(R.string.termux_state_check)
            }
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
