package io.github.mirageyep.personalagent.feature.threads

import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberTextExport
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.threads.Snippets
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import io.github.mirageyep.personalagent.domain.threads.activeAt
import kotlinx.coroutines.launch

data class ThreadRowUi(
    val id: String,
    val title: String,
    val timeText: String,
    val snippet: String? = null,
    val pinned: Boolean = false,
    val archived: Boolean = false
)

data class HitUi(
    val conversationId: String,
    val messageId: String,
    val title: String,
    val excerpt: Snippets.Excerpt,
    val timeText: String
)

data class ThreadsUiState(
    val loading: Boolean = false,
    val archived: Boolean = false,
    val query: String = "",
    val groups: List<Pair<ThreadGroup, List<ThreadRowUi>>> = emptyList(),
    /** Null until a search has finished. */
    val foundThreads: List<ThreadRowUi>? = null,
    val foundMessages: List<HitUi> = emptyList()
)

class ThreadsActions(
    val onOpen: (conversationId: String, messageId: String?) -> Unit = { _, _ -> },
    val onSearch: (String) -> Unit = {},
    val onShowArchived: (Boolean) -> Unit = {},
    val onRename: (id: String, title: String) -> Unit = { _, _ -> },
    val onPin: (id: String, pinned: Boolean) -> Unit = { _, _ -> },
    val onArchive: (id: String, archived: Boolean) -> Unit = { _, _ -> },
    val onExport: (ThreadRowUi) -> Unit = {},
    val onDelete: (String) -> Unit = {}
)

private fun Context.timeText(at: Long) = DateUtils.getRelativeTimeSpanString(this, at).toString()

/** Time for today's threads, date for older ones, in the device format. */
fun Conversation.toRow(context: Context, snippet: String? = null) = ThreadRowUi(
    id = id,
    title = title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.thread_untitled),
    timeText = context.timeText(activeAt),
    snippet = snippet?.takeIf { it.isNotBlank() },
    pinned = pinned,
    archived = archived
)

private fun MessageHit.toUi(context: Context, query: String) = HitUi(
    conversationId,
    messageId,
    conversationTitle?.takeIf { it.isNotBlank() } ?: context.getString(R.string.thread_untitled),
    Snippets.around(text, query),
    context.timeText(at)
)

@Composable
fun ThreadsRoute(
    onOpenChat: (conversationId: String, messageId: String?) -> Unit,
    viewModel: ThreadsViewModel = hiltViewModel()
) {
    val data by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val archived by viewModel.archived.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // A long snackbar stays for 10 seconds, or longer when the accessibility settings ask for more time.
    val undoMs =
        LocalAccessibilityManager.current
            ?.calculateRecommendedTimeoutMillis(
                10_000,
                containsIcons = true,
                containsText = true,
                containsControls = true
            )
            ?.let { if (it >= Long.MAX_VALUE / 2) it else it + 2_000 }
            ?: ThreadActions.UNDO_MS
    val undoLabel = stringResource(R.string.action_undo)
    val deletedText = stringResource(R.string.thread_deleted)
    val archivedText = stringResource(R.string.thread_archived)
    val unarchivedText = stringResource(R.string.thread_unarchived)
    val exported = stringResource(R.string.thread_exported)
    val exportFailed = stringResource(R.string.thread_export_failed)

    fun undoable(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, undoLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    val export =
        rememberTextExport("text/markdown") { ok ->
            scope.launch { snackbar.showSnackbar(if (ok) exported else exportFailed) }
        }
    val state =
        remember(data, query, archived, context) {
            ThreadsUiState(
                loading = data.loading,
                archived = archived,
                query = query,
                groups = data.groups.map { g -> g.group to g.threads.map { it.toRow(context, data.previews[it.id]) } },
                foundThreads = data.results?.threads?.map { it.toRow(context) },
                foundMessages = data.results?.messages.orEmpty().map { it.toUi(context, query) }
            )
        }
    ThreadsScreen(
        state = state,
        snackbar = snackbar,
        actions =
            ThreadsActions(
                onOpen = onOpenChat,
                onSearch = viewModel::search,
                onShowArchived = viewModel::showArchived,
                onRename = { id, title -> viewModel.rename(id, title) },
                onPin = { id, pinned -> viewModel.setPinned(id, pinned) },
                onArchive = { id, archive ->
                    viewModel.setArchived(id, archive)
                    undoable(if (archive) archivedText else unarchivedText) { viewModel.setArchived(id, !archive) }
                },
                onExport = { row -> viewModel.export(row.id, row.title, export) },
                onDelete = { id ->
                    viewModel.delete(id, undoMs)
                    undoable(deletedText) { viewModel.undoDelete(id) }
                }
            )
    )
}

/** Conversations by date, with search over titles and messages. */
@Composable
fun ThreadsScreen(
    state: ThreadsUiState,
    actions: ThreadsActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var renaming by remember { mutableStateOf<ThreadRowUi?>(null) }
    BackHandler(enabled = state.query.isNotEmpty() || state.archived) {
        if (state.query.isNotEmpty()) actions.onSearch("") else actions.onShowArchived(false)
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.archived) {
                PaTopBar(
                    title = stringResource(R.string.threads_archived),
                    onBack = { actions.onShowArchived(false) }
                )
            } else {
                PaTopBar(
                    title = stringResource(R.string.nav_threads),
                    actions = {
                        IconButton(onClick = { actions.onShowArchived(true) }) {
                            Icon(
                                painterResource(R.drawable.ic_archive),
                                contentDescription = stringResource(R.string.threads_show_archived)
                            )
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val nothingYet = state.groups.isEmpty() && state.query.isEmpty()
            if (!nothingYet) SearchField(state.query, actions.onSearch)
            when {
                state.loading -> Unit

                state.query.isNotBlank() -> SearchList(state, actions)

                nothingYet ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (state.archived) ArchiveEmptyState() else ThreadsEmptyState()
                    }

                else -> GroupedList(state.groups, actions) { renaming = it }
            }
        }
    }
    renaming?.let { row ->
        RenameThreadDialog(row.title, { actions.onRename(row.id, it) }) { renaming = null }
    }
}

@Composable
private fun ThreadsEmptyState() = EmptyState(
    icon = R.drawable.ic_forum,
    title = stringResource(R.string.threads_empty_title),
    body = stringResource(R.string.threads_empty_body)
)

@Composable
private fun ArchiveEmptyState() = EmptyState(
    icon = R.drawable.ic_archive,
    title = stringResource(R.string.threads_archived_empty),
    body = stringResource(R.string.threads_archived_empty_body)
)

@Composable
private fun SearchField(query: String, onSearch: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onSearch,
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        placeholder = { Text(stringResource(R.string.threads_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon =
            if (query.isEmpty()) {
                null
            } else {
                {
                    IconButton(onClick = { onSearch("") }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.threads_search_clear)
                        )
                    }
                }
            },
        modifier =
            Modifier
                .widthIn(max = Spacing.contentMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = Spacing.screenCompact, vertical = Spacing.xs)
    )
}

@Composable
private fun GroupedList(
    groups: List<Pair<ThreadGroup, List<ThreadRowUi>>>,
    actions: ThreadsActions,
    onRename: (ThreadRowUi) -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        groups.forEach { (group, rows) ->
            item(key = group.name, contentType = "header") {
                SectionHeader(
                    stringResource(group.labelRes()),
                    Modifier
                        .widthIn(max = Spacing.contentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenCompact)
                )
            }
            items(rows, key = { it.id }, contentType = { "thread" }) { row ->
                SwipeableThread(
                    row,
                    actions,
                    onRename = { onRename(row) },
                    modifier = Modifier.animateItem().widthIn(max = Spacing.contentMaxWidth)
                )
            }
        }
    }
}

private fun ThreadGroup.labelRes() = when (this) {
    ThreadGroup.PINNED -> R.string.threads_pinned
    ThreadGroup.TODAY -> R.string.nav_today
    ThreadGroup.YESTERDAY -> R.string.threads_yesterday
    ThreadGroup.LAST_7_DAYS -> R.string.threads_last_week
    ThreadGroup.OLDER -> R.string.threads_older
}

/** Swipe right to archive, left to delete; long press for everything. */
@Composable
private fun SwipeableThread(
    row: ThreadRowUi,
    actions: ThreadsActions,
    onRename: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val archiveLabel = stringResource(if (row.archived) R.string.thread_unarchive else R.string.thread_archive)
    val deleteLabel = stringResource(R.string.action_delete)
    val colors = MaterialTheme.colorScheme
    SwipeToDismissBox(
        state = swipe,
        modifier =
            modifier.semantics {
                customActions =
                    listOf(
                        CustomAccessibilityAction(archiveLabel) {
                            actions.onArchive(row.id, !row.archived)
                            true
                        },
                        CustomAccessibilityAction(deleteLabel) {
                            actions.onDelete(row.id)
                            true
                        }
                    )
            },
        onDismiss = { direction ->
            if (direction == SwipeToDismissBoxValue.StartToEnd) {
                actions.onArchive(row.id, !row.archived)
            } else {
                actions.onDelete(row.id)
            }
            // The row may come back through Undo, and must not come back swiped away.
            scope.launch { swipe.snapTo(SwipeToDismissBoxValue.Settled) }
        },
        backgroundContent = {
            val deleting = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Row(
                Modifier
                    .fillMaxSize()
                    .background(if (deleting) colors.errorContainer else colors.secondaryContainer)
                    .padding(horizontal = Spacing.xxl),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (deleting) Arrangement.End else Arrangement.Start
            ) {
                Icon(
                    painterResource(
                        when {
                            deleting -> R.drawable.ic_delete
                            row.archived -> R.drawable.ic_unarchive
                            else -> R.drawable.ic_archive
                        }
                    ),
                    contentDescription = null,
                    tint = if (deleting) colors.onErrorContainer else colors.onSecondaryContainer
                )
            }
        }
    ) {
        Box(Modifier.background(colors.surface)) {
            ThreadRow(row, { actions.onOpen(row.id, null) }, onLongClick = { menu = true })
            DropdownMenu(menu, { menu = false }, offset = DpOffset(Spacing.screenCompact, 0.dp)) {
                @Composable
                fun item(label: String, icon: Int, onClick: () -> Unit) = DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
                    onClick = {
                        menu = false
                        onClick()
                    }
                )
                item(stringResource(R.string.thread_rename), R.drawable.ic_edit, onRename)
                if (row.pinned) {
                    item(stringResource(R.string.thread_unpin), R.drawable.ic_keep_off) { actions.onPin(row.id, false) }
                } else {
                    item(stringResource(R.string.thread_pin), R.drawable.ic_keep) { actions.onPin(row.id, true) }
                }
                item(archiveLabel, if (row.archived) R.drawable.ic_unarchive else R.drawable.ic_archive) {
                    actions.onArchive(row.id, !row.archived)
                }
                item(stringResource(R.string.thread_export), R.drawable.ic_download) { actions.onExport(row) }
                item(deleteLabel, R.drawable.ic_delete) { actions.onDelete(row.id) }
            }
        }
    }
}

@Composable
private fun SearchList(state: ThreadsUiState, actions: ThreadsActions) {
    val threads = state.foundThreads ?: return
    if (threads.isEmpty() && state.foundMessages.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = R.drawable.ic_search,
                title = stringResource(R.string.threads_search_empty),
                body = stringResource(R.string.threads_search_empty_body, state.query.trim())
            )
        }
        return
    }
    val rowWidth = Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (threads.isNotEmpty()) {
            item(key = "threads") {
                SectionHeader(
                    stringResource(R.string.nav_threads),
                    rowWidth.padding(horizontal = Spacing.screenCompact)
                )
            }
            items(threads, key = { "t" + it.id }) { row ->
                ThreadRow(row, { actions.onOpen(row.id, null) }, rowWidth, highlight = state.query)
            }
        }
        if (state.foundMessages.isNotEmpty()) {
            item(key = "messages") {
                SectionHeader(
                    stringResource(R.string.threads_messages),
                    rowWidth.padding(horizontal = Spacing.screenCompact)
                )
            }
            items(state.foundMessages, key = { "m" + it.messageId }) { hit ->
                ListTextRow(
                    title = { Text(hit.title, style = MaterialTheme.typography.titleSmall, maxLines = 1) },
                    subtitle = {
                        Text(
                            highlighted(hit.excerpt.text, hit.excerpt.match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    timeText = hit.timeText,
                    onClick = { actions.onOpen(hit.conversationId, hit.messageId) },
                    modifier = rowWidth
                )
            }
        }
    }
}

/** [inset] is the horizontal padding inside the row; use zero where the parent already pads its content. */
@Composable
fun ThreadRow(
    row: ThreadRowUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = Spacing.screenCompact,
    highlight: String = "",
    onLongClick: (() -> Unit)? = null
) {
    val at = if (highlight.isBlank()) -1 else row.title.indexOf(highlight.trim(), ignoreCase = true)
    ListTextRow(
        title = {
            Text(
                highlighted(row.title, if (at < 0) null else at until at + highlight.trim().length),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = if (row.snippet == null) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        subtitle =
            row.snippet?.let { snippet ->
                {
                    Text(
                        snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
        timeText = row.timeText,
        onClick = onClick,
        onLongClick = onLongClick,
        inset = inset,
        modifier = modifier
    )
}

@Composable
private fun ListTextRow(
    title: @Composable () -> Unit,
    subtitle: (@Composable () -> Unit)?,
    timeText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = Spacing.screenCompact,
    onLongClick: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = if (onLongClick != null) stringResource(R.string.thread_options) else null
                )
                .heightIn(min = 56.dp)
                .padding(horizontal = inset, vertical = Spacing.s)
    ) {
        Column(Modifier.weight(1f)) {
            title()
            subtitle?.invoke()
        }
        Text(
            timeText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun highlighted(text: String, range: IntRange?) = buildAnnotatedString {
    if (range == null || range.last >= text.length) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, range.first))
    withStyle(
        SpanStyle(
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            background = MaterialTheme.colorScheme.secondaryContainer,
            fontWeight = FontWeight.SemiBold
        )
    ) { append(text.substring(range)) }
    append(text.substring(range.last + 1))
}
