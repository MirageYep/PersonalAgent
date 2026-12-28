package io.github.mirageyep.personalagent.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** Everything the page can ask for. Defaults do nothing, which keeps previews and tests short. */
class TodaySettingsActions(val onBack: () -> Unit = {}, val onJournal: (Boolean) -> Unit = {})

@Composable
fun TodaySettingsRoute(onBack: () -> Unit, viewModel: TodaySettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val journalTitle = stringResource(R.string.journal_title)
    TodaySettingsScreen(
        state,
        TodaySettingsActions(onBack = onBack, onJournal = { viewModel.setJournal(it, journalTitle) })
    )
}

/** What Home shows of the day, and the journal (PLAN §9.5.3). */
@Composable
fun TodaySettingsScreen(state: TodaySettingsState, actions: TodaySettingsActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.today_settings_title), onBack = actions.onBack) }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.journal_title),
                    supporting = stringResource(R.string.journal_about),
                    checked = state.journal,
                    onChange = actions.onJournal
                )
            }
        }
    }
}
