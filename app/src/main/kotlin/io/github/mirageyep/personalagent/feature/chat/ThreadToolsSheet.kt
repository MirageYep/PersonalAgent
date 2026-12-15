package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.feature.tools.termuxStatusText

/** This thread's coding tools: the switch, Termux, the project folder and what is allowed without asking. */
@Composable
internal fun ThreadToolsContent(
    state: ChatUiState,
    onToolsEnabled: (Boolean) -> Unit,
    onWorkspaceDir: (String) -> Unit,
    onClearGrants: () -> Unit,
    onSetUpTermux: () -> Unit,
    onOpenToolSettings: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.l)) {
        SheetTitle(stringResource(R.string.settings_tools), Modifier.padding(horizontal = Spacing.l))
        SwitchRow(
            title = stringResource(R.string.thread_tools_switch),
            supporting = stringResource(R.string.thread_tools_switch_summary),
            checked = state.toolsOn,
            onChange = onToolsEnabled
        )
        ListRow(
            title = stringResource(R.string.tools_action_setup),
            supporting = termuxStatusText(state.termux),
            leadingIcon = R.drawable.ic_terminal,
            trailing = { Chevron() },
            onClick = onSetUpTermux
        )
        ProjectFolder(state.workspaceRoot, state.workspaceDir.orEmpty(), onWorkspaceDir)
        if (state.toolGrants.isNotEmpty()) {
            val names = state.toolGrants.map { stringResource(toolLabel(it)) }.joinToString(", ")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = Spacing.l, end = Spacing.xs)
            ) {
                Text(
                    stringResource(R.string.thread_tools_granted, names),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClearGrants) { Text(stringResource(R.string.thread_tools_ask_again)) }
            }
        }
        ListRow(
            title = stringResource(R.string.tools_action_settings),
            leadingIcon = R.drawable.ic_tune,
            trailing = { Chevron() },
            onClick = onOpenToolSettings
        )
    }
}

@Composable
private fun ProjectFolder(root: String, current: String, onSave: (String) -> Unit) {
    val field = rememberTextFieldState(current)
    val text = field.text.toString().trim().trim('/')
    val valid = text.isEmpty() || Workspace.isValidProject(text)
    Column(
        Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        OutlinedTextField(
            state = field,
            label = { Text(stringResource(R.string.thread_tools_folder)) },
            prefix = { Text("${root.trimEnd('/')}/") },
            isError = !valid,
            supportingText = {
                Text(
                    if (valid) {
                        stringResource(R.string.thread_tools_folder_hint, root)
                    } else {
                        stringResource(R.string.thread_tools_folder_invalid)
                    }
                )
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onSave(text) }, enabled = valid && text != current) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}
