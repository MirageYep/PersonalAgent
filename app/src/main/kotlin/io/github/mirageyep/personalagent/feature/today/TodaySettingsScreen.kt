package io.github.mirageyep.personalagent.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.withCost
import io.github.mirageyep.personalagent.domain.widget.WidgetKind

/** Everything the page can ask for. Defaults do nothing, which keeps previews and tests short. */
class TodaySettingsActions(
    val onBack: () -> Unit = {},
    val onDay: (Boolean) -> Unit = {},
    val onDayText: (Boolean) -> Unit = {},
    val onMoments: (Boolean) -> Unit = {},
    val onShowHidden: () -> Unit = {},
    val onJournal: (Boolean) -> Unit = {},
    val onAddWidget: (WidgetKind) -> Unit = {},
    val onWidgetGoals: (Boolean) -> Unit = {}
)

@Composable
fun TodaySettingsRoute(onBack: () -> Unit, viewModel: TodaySettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val journalTitle = stringResource(R.string.journal_title)
    var canAdd by remember { mutableStateOf(viewModel.canAddWidgets) }
    LifecycleResumeEffect(viewModel) {
        canAdd = viewModel.canAddWidgets
        onPauseOrDispose {}
    }
    TodaySettingsScreen(
        state,
        TodaySettingsActions(
            onBack = onBack,
            onDay = { viewModel.setDay(it) },
            onDayText = { viewModel.setDayText(it) },
            onMoments = { viewModel.setMoments(it) },
            onShowHidden = { viewModel.showHiddenDays() },
            onJournal = { viewModel.setJournal(it, journalTitle) },
            // What the home screen app does then is up to it. If it refuses, the page says how to do it by hand.
            onAddWidget = { if (!viewModel.addWidget(it)) canAdd = false },
            onWidgetGoals = { viewModel.setWidgetGoals(it) }
        ),
        canAddWidgets = canAdd
    )
}

/** What Home shows of the day, and the journal (PLAN §9.5.3). */
@Composable
fun TodaySettingsScreen(
    state: TodaySettingsState,
    actions: TodaySettingsActions,
    modifier: Modifier = Modifier,
    canAddWidgets: Boolean = true
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.today_settings_title), onBack = actions.onBack) }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.day_title),
                    supporting = stringResource(R.string.day_about),
                    checked = state.day,
                    onChange = actions.onDay
                )
                if (state.day && state.dayHelper != null) {
                    SwitchRow(
                        title = stringResource(R.string.brief_title),
                        supporting =
                            withCost(
                                stringResource(R.string.brief_about, state.dayHelper),
                                R.string.brief_cost,
                                state.dayTextCost
                            ),
                        checked = state.dayText,
                        onChange = actions.onDayText
                    )
                }
            }
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.moments_title),
                    supporting = stringResource(R.string.moments_about),
                    checked = state.moments,
                    onChange = actions.onMoments
                )
                if (state.hiddenDays > 0) {
                    ListRow(
                        title = pluralStringResource(R.plurals.moments_unhide, state.hiddenDays, state.hiddenDays),
                        onClick = actions.onShowHidden
                    )
                }
            }
            RowGroup {
                SwitchRow(
                    title = stringResource(R.string.journal_title),
                    supporting = stringResource(R.string.journal_about),
                    checked = state.journal,
                    onChange = actions.onJournal
                )
            }
            if (state.journal && state.helper != null) {
                Text(
                    withCost(
                        stringResource(R.string.journal_summary_about, state.helper),
                        R.string.journal_summary_cost,
                        state.summaryCost
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.l)
                )
            }
            Widgets(state.widgetGoals, canAddWidgets, actions)
        }
    }
}

/** For the home screen (PLAN §9.6.5). */
@Composable
private fun Widgets(goals: Boolean, canAdd: Boolean, actions: TodaySettingsActions) {
    RowGroup(title = stringResource(R.string.widgets_title)) {
        Text(
            stringResource(R.string.widgets_about),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)
        )
        WidgetRow(R.string.widget_write, R.string.widget_write_about, canAdd) { actions.onAddWidget(WidgetKind.WRITE) }
        WidgetRow(R.string.day_title, R.string.widget_day_about, canAdd) { actions.onAddWidget(WidgetKind.DAY) }
        if (!canAdd) {
            Text(
                stringResource(R.string.widget_by_hand),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)
            )
        }
        SwitchRow(
            title = stringResource(R.string.widget_goals),
            supporting = stringResource(R.string.widget_goals_about),
            checked = goals,
            onChange = actions.onWidgetGoals
        )
    }
}

@Composable
private fun WidgetRow(title: Int, about: Int, canAdd: Boolean, onAdd: () -> Unit) {
    val add = stringResource(R.string.widget_add)
    ListRow(
        title = stringResource(title),
        supporting = stringResource(about),
        trailing =
            if (canAdd) {
                {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                null
            },
        // Only the name of the tap: the row adds the tap itself.
        modifier = if (canAdd) Modifier.semantics { onClick(label = add, action = null) } else Modifier,
        onClick = onAdd.takeIf { canAdd }
    )
}
