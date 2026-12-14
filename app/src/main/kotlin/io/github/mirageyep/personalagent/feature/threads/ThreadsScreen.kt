package io.github.mirageyep.personalagent.feature.threads

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Conversation

data class ThreadRowUi(val id: String, val title: String, val timeText: String)

/** Time for today's threads, date for older ones, in the device format. */
fun Conversation.toRow(context: Context) = ThreadRowUi(
    id = id,
    title = title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.thread_untitled),
    timeText = DateUtils.getRelativeTimeSpanString(context, lastMessageAt ?: createdAt).toString()
)

@Composable
fun ThreadsRoute(onOpenChat: (String) -> Unit, viewModel: ThreadsViewModel = hiltViewModel()) {
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val rows = remember(conversations, context) { conversations?.map { it.toRow(context) } }
    ThreadsScreen(rows, onOpenChat)
}

/** Conversation list, newest first. Grouping, search and row actions arrive in Phase 6. */
@Composable
fun ThreadsScreen(rows: List<ThreadRowUi>?, onOpenChat: (String) -> Unit, modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { PaTopBar(title = stringResource(R.string.nav_threads)) }) { padding ->
        when {
            rows == null -> Unit

            rows.isEmpty() ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = R.drawable.ic_forum,
                        title = stringResource(R.string.threads_empty_title),
                        body = stringResource(R.string.threads_empty_body)
                    )
                }

            else ->
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    items(rows, key = { it.id }) { row ->
                        ThreadRow(row, { onOpenChat(row.id) }, Modifier.widthIn(max = Spacing.contentMaxWidth))
                    }
                }
        }
    }
}

/** [inset] is the horizontal padding inside the row; use zero where the parent already pads its content. */
@Composable
fun ThreadRow(row: ThreadRowUi, onClick: () -> Unit, modifier: Modifier = Modifier, inset: Dp = Spacing.screenCompact) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = inset, vertical = Spacing.s)
    ) {
        Text(
            row.title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            row.timeText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
