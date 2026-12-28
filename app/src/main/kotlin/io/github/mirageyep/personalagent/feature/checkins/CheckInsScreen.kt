package io.github.mirageyep.personalagent.feature.checkins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.feature.tasks.scheduleText

@Composable
fun CheckInsRoute(onBack: () -> Unit, onEditTask: (String) -> Unit, viewModel: CheckInsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CheckInsScreen(state, onBack, onReflection = { onEditTask(ScheduledTask.REFLECTION_ID) })
}

/** What Cupcake does by itself for the user, and when it stays quiet (PLAN §9.5.2). */
@Composable
fun CheckInsScreen(state: CheckInsState, onBack: () -> Unit, onReflection: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.checkins_title), onBack = onBack) }
    ) { padding ->
        if (state.loading) return@Scaffold
        PageColumn(padding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            RowGroup {
                ListRow(
                    title = stringResource(R.string.reflection_title),
                    supporting =
                        state.reflection?.let { reflectionText(it) } ?: stringResource(R.string.reflection_about),
                    leadingIcon = R.drawable.ic_history,
                    trailing = { Chevron() },
                    onClick = onReflection
                )
            }
        }
    }
}

/** When it comes, or that it is paused. */
@Composable
private fun reflectionText(task: ScheduledTask): String {
    val paused = stringResource(R.string.task_paused)
    val schedule = task.recurrence?.let { scheduleText(it) } ?: return paused
    return if (task.enabled) schedule else "$schedule · $paused"
}
