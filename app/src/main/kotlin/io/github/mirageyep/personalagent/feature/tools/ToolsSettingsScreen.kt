package io.github.mirageyep.personalagent.feature.tools

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberNotificationPermissionRequest
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.feature.chat.toolIcon
import io.github.mirageyep.personalagent.feature.chat.toolLabel

@Composable
fun ToolsSettingsRoute(
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
    viewModel: ToolsSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val termux by viewModel.termux.collectAsStateWithLifecycle()
    val notificationsOn by viewModel.notificationsOn.collectAsStateWithLifecycle()
    val exactAlarms by viewModel.exactAlarms.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val allowNotifications = rememberNotificationPermissionRequest { viewModel.refreshPermissions() }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        viewModel.refreshPermissions()
        onPauseOrDispose {}
    }
    ToolsSettingsScreen(
        settings ?: return,
        termux,
        { viewModel.edit(it) },
        onBack,
        onOpenSetup,
        notificationsOn = notificationsOn,
        exactAlarms = exactAlarms,
        onAllowNotifications = allowNotifications,
        onExactAlarms = {
            val intent =
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            runCatching { context.startActivity(intent) }
        }
    )
}

@Composable
fun ToolsSettingsScreen(
    settings: AppSettings,
    termux: ShellStatus?,
    onEdit: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
    notificationsOn: Boolean = true,
    exactAlarms: Boolean = true,
    onAllowNotifications: () -> Unit = {},
    onExactAlarms: () -> Unit = {}
) {
    var editingRoot by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.settings_tools), onBack = onBack) }
    ) { padding ->
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            EverydaySettings(settings, onEdit)
            RowGroup(title = stringResource(R.string.tools_group_notifications)) {
                if (!notificationsOn) {
                    ListRow(
                        title = stringResource(R.string.notifications_off),
                        supporting = stringResource(R.string.notifications_allow),
                        leadingIcon = R.drawable.ic_notifications,
                        trailing = { Chevron() },
                        onClick = onAllowNotifications
                    )
                }
                SwitchRow(
                    title = stringResource(R.string.tools_approval_notify),
                    checked = settings.approvalNotifications,
                    onChange = { on -> onEdit { it.copy(approvalNotifications = on) } },
                    supporting = stringResource(R.string.tools_approval_notify_summary)
                )
                if (!exactAlarms) {
                    ListRow(
                        title = stringResource(R.string.tools_exact_alarms),
                        supporting = stringResource(R.string.tools_exact_alarms_off),
                        leadingIcon = R.drawable.ic_alarm,
                        trailing = { Chevron() },
                        onClick = onExactAlarms
                    )
                }
            }
            SectionHeader(stringResource(R.string.tools_group_coding))
            RowGroup(title = stringResource(R.string.tools_section_termux)) {
                ListRow(
                    title = stringResource(R.string.tools_action_setup),
                    supporting = termuxStatusText(termux),
                    leadingIcon = R.drawable.ic_terminal,
                    trailing = { Chevron() },
                    onClick = onOpenSetup
                )
                ListRow(
                    title = stringResource(R.string.tools_workspace),
                    supporting = settings.termuxWorkspace,
                    leadingIcon = R.drawable.ic_folder_open,
                    trailing = { Chevron() },
                    onClick = { editingRoot = true }
                )
            }
            for (
            (kind, group) in
            listOf(
                ToolKind.READ to R.string.tools_group_read,
                ToolKind.WRITE to R.string.tools_group_write,
                ToolKind.RUN to R.string.tools_group_run
            )
            ) {
                RowGroup(title = stringResource(group)) {
                    for (name in CodingTools.names.filter { CodingTools.kinds[it] == kind }) {
                        PolicyRow(name, kind, ToolCatalog.policy(settings, name)) { policy ->
                            onEdit { it.copy(toolPolicies = it.toolPolicies + (name to policy)) }
                        }
                    }
                }
            }
            RowGroup(title = stringResource(R.string.tools_limits)) {
                ChoiceRow(
                    title = stringResource(R.string.tools_steps),
                    choices = AppSettings.TOOL_MAX_STEPS.map {
                        Choice(it, pluralStringResource(R.plurals.tools_steps_value, it, it))
                    },
                    selected = settings.toolMaxSteps,
                    onSelect = { steps -> onEdit { it.copy(toolMaxSteps = steps) } },
                    about = stringResource(R.string.tools_steps_about)
                )
                ChoiceRow(
                    title = stringResource(R.string.tools_timeout),
                    choices =
                        AppSettings.TOOL_TIMEOUTS_SEC.map {
                            Choice(
                                it,
                                if (it < 60) {
                                    stringResource(R.string.tools_timeout_seconds, it)
                                } else {
                                    stringResource(R.string.tools_timeout_minutes, it / 60)
                                }
                            )
                        },
                    selected = settings.toolTimeoutSec,
                    onSelect = { sec -> onEdit { it.copy(toolTimeoutSec = sec) } },
                    about = stringResource(R.string.tools_timeout_about)
                )
            }
            Text(
                stringResource(R.string.tools_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l)
            )
        }
    }
    if (editingRoot) {
        CupcakeSheet(onDismiss = { editingRoot = false }) { close ->
            WorkspaceRootContent(settings.termuxWorkspace, onSave = { root ->
                onEdit { it.copy(termuxWorkspace = root) }
                close()
            }, onCancel = close)
        }
    }
}

/** Everyday tools and the web (PLAN §9.3.12): one switch, a policy per tool, local addresses and web search. */
@Composable
private fun EverydaySettings(settings: AppSettings, onEdit: ((AppSettings) -> AppSettings) -> Unit) {
    RowGroup(title = stringResource(R.string.tools_group_everyday)) {
        SwitchRow(
            title = stringResource(R.string.tools_everyday_switch),
            checked = settings.everydayTools,
            onChange = { on -> onEdit { it.copy(everydayTools = on) } },
            supporting = stringResource(R.string.tools_everyday_switch_summary)
        )
        if (settings.everydayTools) {
            for (name in EverydayTools.names) {
                EverydayPolicyRow(name, ToolCatalog.policy(settings, name)) { policy ->
                    onEdit { it.copy(toolPolicies = it.toolPolicies + (name to policy)) }
                }
            }
        }
    }
    if (settings.everydayTools) {
        Text(
            stringResource(R.string.tools_ask_after_web),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l)
        )
    }
    RowGroup(title = stringResource(R.string.tools_group_web)) {
        SwitchRow(
            title = stringResource(R.string.tools_local_addresses),
            checked = settings.webFetchLocalNetwork,
            onChange = { on -> onEdit { it.copy(webFetchLocalNetwork = on) } },
            supporting = stringResource(R.string.tools_local_addresses_summary)
        )
        SwitchRow(
            title = stringResource(R.string.tools_web_search),
            checked = settings.webSearch,
            onChange = { on -> onEdit { it.copy(webSearch = on) } },
            supporting = stringResource(R.string.tools_web_search_summary)
        )
        if (settings.webSearch) {
            ChoiceRow(
                title = stringResource(R.string.tools_web_search_uses),
                choices = AppSettings.WEB_SEARCH_MAX_USES.map { Choice(it, it.toString()) },
                selected = settings.webSearchMaxUses,
                onSelect = { uses -> onEdit { it.copy(webSearchMaxUses = uses) } }
            )
        }
    }
}

@Composable
private fun EverydayPolicyRow(name: String, policy: ToolPolicy, onSelect: (ToolPolicy) -> Unit) {
    val auto = if (name == EverydayTools.WEB_FETCH) R.string.tool_policy_auto_risky else R.string.tool_policy_auto
    ChoiceRow(
        title = stringResource(toolLabel(name)),
        choices =
            listOf(
                Choice(ToolPolicy.ASK, stringResource(R.string.tool_policy_ask)),
                Choice(ToolPolicy.AUTO, stringResource(auto)),
                Choice(ToolPolicy.OFF, stringResource(R.string.tool_policy_off))
            ),
        selected = policy,
        onSelect = onSelect,
        about =
            stringResource(
                when (name) {
                    EverydayTools.GET_TIME -> R.string.tools_about_get_time
                    EverydayTools.WEB_FETCH -> R.string.tools_about_web_fetch
                    EverydayTools.SEARCH_NOTES -> R.string.tools_about_search_notes
                    EverydayTools.SAVE_NOTE -> R.string.tools_about_save_note
                    EverydayTools.CREATE_REMINDER -> R.string.tools_about_create_reminder
                    else -> R.string.tools_about_remember
                }
            ),
        leadingIcon = toolIcon(name)
    )
}

@Composable
private fun PolicyRow(name: String, kind: ToolKind, policy: ToolPolicy, onSelect: (ToolPolicy) -> Unit) {
    val auto = if (kind == ToolKind.RUN) R.string.tool_policy_auto_risky else R.string.tool_policy_auto
    ChoiceRow(
        title = stringResource(toolLabel(name)),
        choices =
            listOf(
                Choice(ToolPolicy.ASK, stringResource(R.string.tool_policy_ask)),
                Choice(ToolPolicy.AUTO, stringResource(auto)),
                Choice(ToolPolicy.OFF, stringResource(R.string.tool_policy_off))
            ),
        selected = policy,
        onSelect = onSelect,
        about =
            stringResource(
                when (kind) {
                    ToolKind.READ -> R.string.tools_about_read
                    ToolKind.WRITE -> R.string.tools_about_write
                    ToolKind.RUN -> R.string.tools_about_run
                }
            ),
        leadingIcon = toolIcon(name)
    )
}

/** A text field for the workspace root; only a valid root can be saved. */
@Composable
internal fun WorkspaceRootContent(current: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val field = rememberTextFieldState(current)
    val text = field.text.toString().trim()
    val valid = Workspace.isValidRoot(text)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        SheetTitle(stringResource(R.string.tools_workspace), supporting = stringResource(R.string.tools_workspace_hint))
        OutlinedTextField(
            state = field,
            label = { Text(stringResource(R.string.tools_workspace)) },
            isError = !valid,
            supportingText = if (valid) null else ({ Text(stringResource(R.string.tools_workspace_invalid)) }),
            lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.fillMaxWidth().padding(bottom = Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End)
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            Button(onClick = {
                onSave(text.trimEnd('/'))
            }, enabled = valid) { Text(stringResource(R.string.action_save)) }
        }
    }
}

@Composable
internal fun termuxStatusText(status: ShellStatus?): String? = when (status?.readiness) {
    null -> null
    ShellReadiness.READY -> stringResource(R.string.termux_status_ready, status.version.orEmpty())
    ShellReadiness.NOT_INSTALLED -> stringResource(R.string.termux_status_not_installed)
    ShellReadiness.UNSUPPORTED_BUILD -> stringResource(R.string.termux_status_unsupported)
    ShellReadiness.TOO_OLD -> stringResource(R.string.termux_status_too_old, status.version.orEmpty())
    ShellReadiness.NEEDS_PERMISSION -> stringResource(R.string.termux_status_permission)
}
