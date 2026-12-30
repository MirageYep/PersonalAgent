package io.github.mirageyep.personalagent.feature.threads

import android.content.Context
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaSnackbarHost
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.marked
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberTextExport
import io.github.mirageyep.personalagent.core.ui.wideWindow
import io.github.mirageyep.personalagent.domain.model.Conversation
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
    val archived: Boolean = false,
    /** Places in the title that a search found. */
    val marks: List<IntRange> = emptyList()
)

/** The journal's own row. [chat] is null when the next tap makes it. */
data class JournalRowUi(val title: String, val chat: ThreadRowUi? = null)

data class HitUi(
    val conversationId: String,
    val messageId: String,
    val title: String,
    val excerpt: Snippets.Excerpt,
    val timeText: String
)

data class NoteHitUi(
    val id: String,
    val title: String,
    val marks: List<IntRange>,
    val excerpt: Snippets.Excerpt,
    val timeText: String
)

data class FoundUi(
    /** What was typed for this search. */
    val typed: String,
    /** More than one word, or words in quotation marks. */
    val severalWords: Boolean = false,
    /** A long Chinese run: spaces could find more. */
    val tip: Boolean = false,
    val threads: List<ThreadRowUi> = emptyList(),
    val notes: List<NoteHitUi> = emptyList(),
    val messages: List<HitUi> = emptyList(),
    val more: Boolean = false
) {
    val count: Int get() = threads.size + notes.size + messages.size
}

data class ThreadsUiState(
    val loading: Boolean = false,
    val archived: Boolean = false,
    val query: String = "",
    /** Null while there is no journal. */
    val journal: JournalRowUi? = null,
    val groups: List<Pair<ThreadGroup, List<ThreadRowUi>>> = emptyList(),
    /** Null until a search has finished. */
    val found: FoundUi? = null,
    /** The chat that is being managed. */
    val details: ThreadDetailsUi? = null
)

class ThreadsActions(
    val onOpen: (conversationId: String, messageId: String?) -> Unit = { _, _ -> },
    val onOpenNote: (id: String) -> Unit = {},
    val onOpenJournal: () -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onShowArchived: (Boolean) -> Unit = {},
    /** Opens the details of a chat; null closes them. */
    val onManage: (id: String?) -> Unit = {},
    val onRename: (id: String, title: String) -> Unit = { _, _ -> },
    val onPin: (id: String, pinned: Boolean) -> Unit = { _, _ -> },
    val onArchive: (id: String, archived: Boolean) -> Unit = { _, _ -> },
    val onExport: (id: String, title: String) -> Unit = { _, _ -> },
    val onDelete: (String) -> Unit = {}
)

private fun Context.timeText(at: Long) = DateUtils.getRelativeTimeSpanString(this, at).toString()

/** Time for today's threads, date for older ones, in the device format. */
fun Conversation.toRow(context: Context, snippet: String? = null) = ThreadRowUi(
    id = id,
    title = title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.thread_untitled),
    timeText = context.timeText(activeAt),
    snippet = snippet?.takeIf { it.isNotBlank() },
    archived = archived
)

private fun SearchResults.toUi(context: Context) = FoundUi(
    typed = typed,
    severalWords = query.parts.size > 1,
    tip = query.isLongRun,
    threads = threads.map { it.thread.toRow(context).copy(marks = it.marks) },
    notes = notes.map { NoteHitUi(it.id, it.title, it.marks, it.excerpt, context.timeText(it.at)) },
    messages =
        messages.map {
            val title = it.title?.takeIf(String::isNotBlank) ?: context.getString(R.string.thread_untitled)
            HitUi(it.conversationId, it.messageId, title, it.excerpt, context.timeText(it.at))
        },
    more = more
)

@Composable
fun ThreadsRoute(
    onOpenChat: (conversationId: String, messageId: String?) -> Unit,
    onOpenNote: (id: String) -> Unit,
    onOpenSettings: () -> Unit,
    handlesBack: Boolean,
    viewModel: ThreadsViewModel = hiltViewModel(),
    listState: LazyListState = rememberLazyListState(),
    /** The chat that is open. */
    selected: String? = null,
    /** In the header beside other pages. Otherwise Home and a chat in its place have a button of their own. */
    onNewChat: (() -> Unit)? = null
) {
    val data by viewModel.state.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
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
    val journalTitle = stringResource(R.string.journal_title)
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
    val found = remember(data.results, context) { data.results?.toUi(context) }
    val state =
        remember(data, details, found, query, archived, context, journalTitle) {
            ThreadsUiState(
                loading = data.loading,
                archived = archived,
                query = query,
                journal =
                    data.journal.takeIf { it.on }?.let { j ->
                        val row = j.chat?.toRow(context, data.previews[j.chat.id])
                        JournalRowUi(j.chat?.title?.takeIf { it.isNotBlank() } ?: journalTitle, row)
                    },
                groups = data.groups.map { g -> g.group to g.threads.map { it.toRow(context, data.previews[it.id]) } },
                found = found,
                details =
                    details?.let { it.toUi(context, journal = data.journal.on && it.chat.id == data.journal.chat?.id) }
            )
        }
    ThreadsScreen(
        state = state,
        snackbar = snackbar,
        onOpenSettings = onOpenSettings,
        handlesBack = handlesBack,
        listState = listState,
        selected = selected,
        onNewChat = onNewChat,
        actions =
            ThreadsActions(
                onOpen = onOpenChat,
                onOpenNote = onOpenNote,
                onOpenJournal = { viewModel.openJournal(journalTitle) { onOpenChat(it, null) } },
                onSearch = viewModel::search,
                onShowArchived = viewModel::showArchived,
                onManage = viewModel::manage,
                onRename = { id, title -> viewModel.rename(id, title) },
                onPin = { id, pinned -> viewModel.setPinned(id, pinned) },
                onArchive = { id, archive ->
                    viewModel.setArchived(id, archive)
                    undoable(if (archive) archivedText else unarchivedText) { viewModel.setArchived(id, !archive) }
                },
                onExport = { id, title -> viewModel.export(id, title, export) },
                onDelete = { id ->
                    viewModel.delete(id, undoMs)
                    undoable(deletedText) { viewModel.undoDelete(id) }
                }
            )
    )
}

/**
 * The chats, on a page beside Home or in the left pane: by date, with search over titles, messages and notes, the archive
 * and the way to Settings. A tap opens a chat, a long press its details with everything that can be done with it.
 */
@Composable
fun ThreadsScreen(
    state: ThreadsUiState,
    actions: ThreadsActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onOpenSettings: () -> Unit = {},
    /** False while the page closes or the list stands beside another one: then Back is not for a search or the archive. */
    handlesBack: Boolean = true,
    /** Where the list of the chats is scrolled to. */
    listState: LazyListState = rememberLazyListState(),
    /** The chat that is open. */
    selected: String? = null,
    /** In the header beside other pages. Otherwise Home and a chat in its place have a button of their own. */
    onNewChat: (() -> Unit)? = null
) {
    // Its id and title.
    var renaming by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    BackHandler(enabled = handlesBack && (state.query.isNotEmpty() || state.archived)) {
        if (state.query.isNotEmpty()) actions.onSearch("") else actions.onShowArchived(false)
    }
    // The lists scroll behind the navigation bar, as on every page.
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    Box(modifier.fillMaxSize().windowInsetsPadding(sides).imePadding()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            ChatsHeader(state.archived, actions.onShowArchived, onOpenSettings, onNewChat)
            val width = Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()
            val nothingYet = state.groups.isEmpty() && state.query.isEmpty()
            if (!nothingYet) {
                SearchField(
                    state.query,
                    actions.onSearch,
                    stringResource(R.string.threads_search),
                    // As wide as the mark of an open chat below it.
                    width.padding(horizontal = Spacing.s, vertical = Spacing.xs)
                )
            }
            val journal = state.journal?.takeIf { !state.archived && state.query.isBlank() && !state.loading }
            journal?.let { JournalItem(it, actions, selected, width) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.loading -> Unit

                    state.query.isNotBlank() -> SearchList(state, actions, selected, width)

                    nothingYet ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (state.archived) ArchiveEmptyState() else ThreadsEmptyState()
                        }

                    else -> GroupedList(state.groups, listState, actions, selected, width)
                }
            }
        }
        PaSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    state.details?.let { details ->
        CupcakeSheet(onDismiss = { actions.onManage(null) }) { close ->
            ThreadDetailsContent(details, actions, onRename = { renaming = details.id to details.title }, close)
        }
    }
    renaming?.let { (id, title) ->
        RenameThreadDialog(title, { actions.onRename(id, it) }) { renaming = null }
    }
}

/** Like the top bar of other pages, but without a color of its own, for the left pane. */
@Composable
private fun ChatsHeader(
    archived: Boolean,
    onShowArchived: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onNewChat: (() -> Unit)?
) {
    Row(
        Modifier.fillMaxWidth().height(Spacing.topBarHeight).padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(if (archived) R.string.threads_archived else R.string.sessions_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f).padding(start = Spacing.m).semantics { heading() }
        )
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            // Also the way back: beside other pages Android's gesture is for those.
            IconToggleButton(
                checked = archived,
                onCheckedChange = onShowArchived,
                colors =
                    IconButtonDefaults.iconToggleButtonColors(
                        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
            ) {
                Icon(
                    painterResource(R.drawable.ic_archive),
                    contentDescription = stringResource(R.string.threads_show_archived)
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.settings_title)
                )
            }
            onNewChat?.let { NewChatButton(it) }
        }
    }
}

/** Opens the chats from Home, or from the chat in its place. Nothing in a wide window, where they stand beside it. */
@Composable
fun ChatsButton(onClick: () -> Unit) {
    if (wideWindow()) return
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_menu),
            contentDescription = stringResource(R.string.sessions_open),
            // As quiet as the buttons at the other end of the bar.
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun NewChatButton(onClick: () -> Unit) = IconButton(onClick = onClick) {
    Icon(painterResource(R.drawable.ic_edit_square), contentDescription = stringResource(R.string.new_chat))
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
private fun GroupedList(
    groups: List<Pair<ThreadGroup, List<ThreadRowUi>>>,
    listState: LazyListState,
    actions: ThreadsActions,
    selected: String?,
    rowWidth: Modifier
) {
    // Before the list is laid out anew: at its top it stays at the top. By itself it would hold on to the row that was
    // first, and what comes above it, such as the first chat of a day or one that was pinned, would be out of sight.
    DisposableEffect(groups) {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
        onDispose {}
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        listState,
        contentPadding = roomBelow(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        groups.forEach { (group, rows) ->
            item(key = group.name, contentType = "header") {
                SectionHeader(stringResource(group.labelRes()), rowWidth.padding(horizontal = Spacing.l))
            }
            items(rows, key = { it.id }, contentType = { "thread" }) { row ->
                ThreadItem(row, actions, row.id == selected, rowWidth.animateItem())
            }
        }
    }
}

@Composable
private fun roomBelow() =
    PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + Spacing.xxl)

private fun ThreadGroup.labelRes() = when (this) {
    ThreadGroup.PINNED -> R.string.threads_pinned
    ThreadGroup.TODAY -> R.string.nav_today
    ThreadGroup.YESTERDAY -> R.string.threads_yesterday
    ThreadGroup.LAST_7_DAYS -> R.string.threads_last_week
    ThreadGroup.OLDER -> R.string.threads_older
}

/** Always first. */
@Composable
private fun JournalItem(
    journal: JournalRowUi,
    actions: ThreadsActions,
    selected: String?,
    modifier: Modifier = Modifier
) {
    val chat = journal.chat
    ThreadRow(
        // Without a message there is no time worth showing.
        row = chat?.copy(timeText = if (chat.snippet == null) "" else chat.timeText)
            ?: ThreadRowUi("", journal.title, ""),
        onClick = actions.onOpenJournal,
        modifier = if (chat == null) modifier else modifier.shortcuts(deleteAction(chat.id, actions)),
        onManage = chat?.let { { actions.onManage(it.id) } },
        selected = chat != null && chat.id == selected,
        icon = R.drawable.ic_menu_book
    )
}

/** Tap to open; long press for everything else. */
@Composable
private fun ThreadItem(row: ThreadRowUi, actions: ThreadsActions, selected: Boolean, modifier: Modifier = Modifier) {
    val archive =
        CustomAccessibilityAction(
            stringResource(if (row.archived) R.string.thread_unarchive else R.string.thread_archive)
        ) {
            actions.onArchive(row.id, !row.archived)
            true
        }
    ThreadRow(
        row,
        { actions.onOpen(row.id, null) },
        modifier.shortcuts(archive, deleteAction(row.id, actions)),
        onManage = { actions.onManage(row.id) },
        selected = selected
    )
}

/** What is done most often, for screen readers without a way through the details. */
private fun Modifier.shortcuts(vararg actions: CustomAccessibilityAction) = semantics {
    customActions = actions.toList()
}

@Composable
private fun deleteAction(id: String, actions: ThreadsActions) =
    CustomAccessibilityAction(stringResource(R.string.action_delete)) {
        actions.onDelete(id)
        true
    }

@Composable
private fun SearchList(state: ThreadsUiState, actions: ThreadsActions, selected: String?, rowWidth: Modifier) {
    val found = state.found ?: return
    ResultsAnnouncer(found)
    val threads = found.threads
    if (found.count == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = R.drawable.ic_search,
                title = stringResource(R.string.threads_search_empty),
                body = emptyText(found)
            )
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = roomBelow(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (threads.isNotEmpty()) {
            item(key = "threads") {
                SectionHeader(
                    stringResource(R.string.nav_threads),
                    rowWidth.padding(horizontal = Spacing.l)
                )
            }
            items(threads, key = { "t" + it.id }) { row ->
                ThreadRow(
                    row,
                    { actions.onOpen(row.id, null) },
                    rowWidth,
                    onManage = { actions.onManage(row.id) },
                    selected = row.id == selected
                )
            }
        }
        if (found.notes.isNotEmpty()) {
            item(key = "notes") {
                SectionHeader(stringResource(R.string.nav_notes), rowWidth.padding(horizontal = Spacing.l))
            }
            items(found.notes, key = { "n" + it.id }) { note ->
                ListTextRow(
                    title = {
                        Text(
                            highlighted(note.title, note.marks),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    subtitle = { Excerpt(note.excerpt) },
                    timeText = note.timeText,
                    onClick = { actions.onOpenNote(note.id) },
                    modifier = rowWidth
                )
            }
        }
        if (found.messages.isNotEmpty()) {
            item(key = "messages") {
                SectionHeader(
                    stringResource(R.string.threads_messages),
                    rowWidth.padding(horizontal = Spacing.l)
                )
            }
            items(found.messages, key = { "m" + it.messageId }) { hit ->
                ListTextRow(
                    title = { Text(hit.title, style = MaterialTheme.typography.titleSmall, maxLines = 1) },
                    subtitle = { Excerpt(hit.excerpt) },
                    timeText = hit.timeText,
                    onClick = { actions.onOpen(hit.conversationId, hit.messageId) },
                    modifier = rowWidth,
                    onManage = { actions.onManage(hit.conversationId) }
                )
            }
            if (found.more) {
                item(key = "more") {
                    Text(
                        stringResource(R.string.threads_search_newest, ThreadsViewModel.MAX_MESSAGES),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = rowWidth.padding(horizontal = Spacing.l, vertical = Spacing.m)
                    )
                }
            }
        }
    }
}

@Composable
private fun Excerpt(excerpt: Snippets.Excerpt) = Text(
    highlighted(excerpt.text, excerpt.matches),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 3,
    overflow = TextOverflow.Ellipsis
)

@Composable
private fun emptyText(found: FoundUi): String {
    val text =
        if (found.severalWords) {
            stringResource(R.string.threads_search_empty_words)
        } else {
            stringResource(R.string.threads_search_empty_body, found.typed)
        }
    return if (found.tip) text + "\n\n" + stringResource(R.string.threads_search_tip) else text
}

/** Tells screen readers how much a search found, once it has finished and not at every letter. */
@Composable
private fun ResultsAnnouncer(found: FoundUi) {
    val text =
        if (found.count == 0) {
            stringResource(R.string.threads_search_empty)
        } else {
            pluralStringResource(R.plurals.threads_search_results, found.count, found.count)
        }
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = text
        }
    )
}

@Composable
fun ThreadRow(
    row: ThreadRowUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A long press. */
    onManage: (() -> Unit)? = null,
    @DrawableRes icon: Int? = null,
    selected: Boolean = false
) {
    val muted = MaterialTheme.colorScheme.run { if (selected) onSecondaryContainer else onSurfaceVariant }
    ListTextRow(
        title = {
            Text(
                highlighted(row.title, row.marks),
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) muted else Color.Unspecified,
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
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
        timeText = row.timeText,
        onClick = onClick,
        onManage = onManage,
        icon = icon,
        selected = selected,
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
    /** A long press. */
    onManage: (() -> Unit)? = null,
    @DrawableRes icon: Int? = null,
    selected: Boolean = false
) {
    val muted = MaterialTheme.colorScheme.run { if (selected) onSecondaryContainer else onSurfaceVariant }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.s)
                .clip(MaterialTheme.shapes.medium)
                .marked(selected)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onManage,
                    onLongClickLabel = if (onManage != null) stringResource(R.string.thread_manage) else null
                )
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.s, vertical = Spacing.s)
    ) {
        icon?.let {
            Icon(
                painterResource(it),
                contentDescription = null,
                tint = muted,
                modifier = Modifier.size(24.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            title()
            subtitle?.invoke()
        }
        Text(
            timeText,
            style = MaterialTheme.typography.labelMedium,
            color = muted
        )
    }
}

@Composable
private fun highlighted(text: String, marks: List<IntRange>): AnnotatedString {
    val style =
        SpanStyle(
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            background = MaterialTheme.colorScheme.secondaryContainer,
            fontWeight = FontWeight.SemiBold
        )
    return buildAnnotatedString {
        append(text)
        marks.filter { it.last < text.length }.forEach { addStyle(style, it.first, it.last + 1) }
    }
}
