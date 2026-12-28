package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** What the last run of tidying up did: each memory that stayed, and what it replaced. */
data class TidiedUi(val id: String, val dateText: String, val changes: List<TidiedChangeUi>)

data class TidiedChangeUi(val memoryId: String, val content: String, val replaced: List<String>)

/** [onUndo] gets the memory whose change is taken back, or null for all of them. */
@Composable
fun TidiedContent(tidied: TidiedUi, onUndo: (memoryId: String?) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        SheetTitle(
            stringResource(R.string.memory_tidy_title),
            supporting = stringResource(R.string.memory_tidy_sheet_about)
        )
        for (change in tidied.changes) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l)
            ) {
                Row(
                    Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.s, bottom = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier.weight(1f).padding(vertical = Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        Text(change.content, style = MaterialTheme.typography.bodyLarge)
                        for (old in change.replaced) {
                            Text(
                                old,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = { onUndo(change.memoryId) }) { Text(stringResource(R.string.action_undo)) }
                }
            }
        }
        if (tidied.changes.size > 1) {
            TextButton(onClick = { onUndo(null) }, modifier = Modifier.padding(horizontal = Spacing.xs)) {
                Text(stringResource(R.string.memory_undo_all))
            }
        }
    }
}
