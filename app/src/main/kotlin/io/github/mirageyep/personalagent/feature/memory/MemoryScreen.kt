package io.github.mirageyep.personalagent.feature.memory

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.PillShape
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.model.MemoryType
import kotlinx.coroutines.launch

data class MemoryUiState(
    val loading: Boolean = false,
    val review: List<MemoryUi> = emptyList(),
    val filter: MemoryFilter = MemoryFilter(),
    val shown: List<MemoryUi> = emptyList(),
    val total: Int = 0,
    val archivedCount: Int = 0,
    val tidied: TidiedUi? = null,
    val lifeMap: Boolean = false
)

class MemoryActions(
    val onBack: () -> Unit = {},
    val onOpenSource: (conversationId: String, messageId: String?) -> Unit = { _, _ -> },
    val onFilter: (MemoryFilter) -> Unit = {},
    val onAdd: (String, MemoryType) -> Unit = { _, _ -> },
    val onEdit: (id: String, text: String, type: MemoryType) -> Unit = { _, _, _ -> },
    val onPin: (id: String, pinned: Boolean) -> Unit = { _, _ -> },
    val onArchive: (id: String, archived: Boolean) -> Unit = { _, _ -> },
    val onDelete: (String) -> Unit = {},
    val onKeep: (String) -> Unit = {},
    val onDiscard: (String) -> Unit = {},
    val onUndoTidied: (memoryId: String?) -> Unit = {},
    val onOpenLifeMap: () -> Unit = {}
)

@Composable
fun MemoryRoute(
    onBack: () -> Unit,
    onOpenSource: (conversationId: String, messageId: String?) -> Unit,
    onOpenLifeMap: () -> Unit,
    viewModel: MemoryViewModel = hiltViewModel()
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val state =
        remember(data, context) {
            MemoryUiState(
                loading = data.loading,
                review = data.review.map { (m, replaces) -> m.toUi(context, replaces) },
                filter = data.filter,
                shown = data.shown.map { it.toUi(context) },
                total = data.total,
                archivedCount = data.archivedCount,
                tidied =
                    data.tidied?.let { run ->
                        val changes =
                            run.changes.map { c ->
                                TidiedChangeUi(c.memory.id, c.memory.content, c.replaced.map { it.content })
                            }
                        TidiedUi(run.id, mediumDate(run.at), changes)
                    },
                lifeMap = data.lifeMap
            )
        }

    MemoryScreen(
        state = state,
        snackbar = snackbar,
        actions = memoryActions(viewModel, snackbar, onBack, onOpenSource, onOpenLifeMap)
    )
}

/** What can be done with memories, also from the Life map. The snackbar offers Undo. */
@Composable
internal fun memoryActions(
    viewModel: MemoryViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenSource: (conversationId: String, messageId: String?) -> Unit,
    onOpenLifeMap: () -> Unit = {}
): MemoryActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.action_undo)
    val deleted = stringResource(R.string.memory_deleted)
    val deletedAll = stringResource(R.string.memory_deleted_all)
    val archivedText = stringResource(R.string.memory_archived)

    fun undoable(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }
    return MemoryActions(
        onOpenLifeMap = onOpenLifeMap,
        onBack = onBack,
        onOpenSource = onOpenSource,
        onFilter = viewModel::setFilter,
        onAdd = { text, type -> viewModel.add(text, type) },
        onEdit = { id, text, type -> viewModel.edit(id, text, type) },
        onPin = { id, pinned -> viewModel.setPinned(id, pinned) },
        onArchive = { id, archive ->
            viewModel.setArchived(id, archive)
            if (archive) undoable(archivedText) { viewModel.setArchived(id, false) }
        },
        onDelete = { id ->
            viewModel.delete(id) {
                undoable(if (it.memories.size > 1) deletedAll else deleted) { viewModel.restore(it) }
            }
        },
        onKeep = { viewModel.approve(it) },
        onDiscard = { viewModel.reject(it) },
        onUndoTidied = { memoryId ->
            viewModel.data.value.tidied?.let { run ->
                viewModel.undoRun(run.id, memoryId) { kept ->
                    val text = context.resources.getQuantityString(R.plurals.memory_undo_kept, kept, kept)
                    scope.launch { snackbar.showSnackbar(text) }
                }
            }
        }
    )
}

/**
 * Everything the app remembers about the user, all of it editable: a search field, and each memory on its own card.
 * How it learns, and "About you", are in Settings.
 */
@Composable
fun MemoryScreen(
    state: MemoryUiState,
    actions: MemoryActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MemoryUi?>(null) }
    var tidied by rememberSaveable { mutableStateOf(false) }
    val filter = state.filter
    val leaveArchive = { actions.onFilter(filter.copy(archived = false)) }
    BackHandler(enabled = filter.archived, onBack = leaveArchive)
    // A sheet opens over a focused search field: without this, closing it brings the keyboard back over Undo.
    val focus = LocalFocusManager.current
    val open = { memory: MemoryUi ->
        focus.clearFocus()
        editing = memory
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)))
        },
        topBar = {
            PaTopBar(
                title = stringResource(if (filter.archived) R.string.threads_archived else R.string.nav_memory),
                onBack = if (filter.archived) leaveArchive else actions.onBack,
                actions = {
                    if (!filter.archived) {
                        IconButton(onClick = {
                            focus.clearFocus()
                            adding = true
                        }) {
                            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.memory_add))
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) return@Scaffold
        val row =
            Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth().padding(horizontal = Spacing.screenCompact)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val nothing = state.total == 0 && state.archivedCount == 0
            if (!nothing) {
                item(key = "search") {
                    SearchField(
                        filter.query,
                        { actions.onFilter(filter.copy(query = it)) },
                        stringResource(R.string.memory_search),
                        row.padding(vertical = Spacing.xs)
                    )
                }
            }
            if (state.lifeMap && !filter.archived && filter.query.isBlank()) {
                item(key = "life-map") {
                    RowGroup(row.animateItem()) {
                        ListRow(
                            title = stringResource(R.string.life_map_title),
                            supporting = stringResource(R.string.life_map_row),
                            leadingIcon = R.drawable.ic_map,
                            trailing = { Chevron() },
                            onClick = actions.onOpenLifeMap
                        )
                    }
                }
            }
            if (state.tidied != null && !filter.archived && filter.query.isBlank()) {
                item(key = "tidied") {
                    Box(row.animateItem()) {
                        TextButton(onClick = {
                            focus.clearFocus()
                            tidied = true
                        }) {
                            val count = state.tidied.changes.size
                            Text(
                                pluralStringResource(R.plurals.memory_tidied, count, count, state.tidied.dateText),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
            if (state.review.isNotEmpty() && !filter.archived) {
                item(key = "review-header") { SectionHeader(stringResource(R.string.memory_review), row) }
                items(state.review, key = { it.id }) { ReviewCard(it, actions, row.animateItem()) }
            }
            if (nothing) {
                if (state.review.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            icon = R.drawable.ic_neurology,
                            title = stringResource(R.string.memory_empty_title),
                            body = stringResource(R.string.memory_empty_body),
                            modifier = row.padding(top = Spacing.xxl)
                        )
                    }
                }
                return@LazyColumn
            }
            if (state.shown.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.memory_none_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = row.padding(vertical = Spacing.m)
                    )
                }
            }
            val (pinned, others) = state.shown.partition { it.pinned && !filter.archived }
            if (pinned.isNotEmpty()) {
                item(key = "pinned-header") { SectionHeader(stringResource(R.string.threads_pinned), row) }
                items(pinned, key = { it.id }) { MemoryCard(it, row.animateItem()) { open(it) } }
                if (others.isNotEmpty()) {
                    item(key = "other-header") { SectionHeader(stringResource(R.string.memory_others), row) }
                }
            }
            items(others, key = { it.id }) { MemoryCard(it, row.animateItem()) { open(it) } }
            if (!filter.archived && state.archivedCount > 0) {
                item(key = "archive") {
                    Box(row) {
                        TextButton(onClick = { actions.onFilter(filter.copy(archived = true)) }) {
                            Icon(painterResource(R.drawable.ic_archive), null, Modifier.size(18.dp))
                            Text(
                                stringResource(R.string.memory_archive_count, state.archivedCount),
                                Modifier.padding(start = Spacing.s)
                            )
                        }
                    }
                }
            }
        }
    }
    if (tidied) {
        // It closes with its last change.
        if (state.tidied == null) {
            LaunchedEffect(Unit) { tidied = false }
        } else {
            CupcakeSheet({ tidied = false }) { close ->
                TidiedContent(state.tidied, { id ->
                    if (id == null || state.tidied.changes.size == 1) close()
                    actions.onUndoTidied(id)
                })
            }
        }
    }
    if (adding) MemoryEditorSheet(null, actions.onAdd, { adding = false })
    editing?.let { EditMemorySheet(it, actions) { editing = null } }
}

/** Corrects a memory, pins, archives or deletes it. */
@Composable
internal fun EditMemorySheet(memory: MemoryUi, actions: MemoryActions, onDismiss: () -> Unit) = MemoryEditorSheet(
    memory = memory,
    onSave = { text, type -> actions.onEdit(memory.id, text, type) },
    onDismiss = onDismiss
) {
    MemoryRowActions(memory, actions, onDismiss)
}

@Composable
private fun ReviewCard(memory: MemoryUi, actions: MemoryActions, modifier: Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.m)) {
            Text(memory.content, style = MaterialTheme.typography.bodyLarge)
            for (old in memory.replaces) {
                Text(
                    stringResource(R.string.memory_replaces, old),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { actions.onDiscard(memory.id) }) {
                    Text(stringResource(R.string.memory_discard))
                }
                TextButton(onClick = { actions.onKeep(memory.id) }) { Text(stringResource(R.string.memory_keep)) }
            }
        }
    }
}

/** One memory on its own card: what it says, then its kind, flags and date on a quieter line. */
@Composable
internal fun MemoryCard(
    memory: MemoryUi,
    modifier: Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier
            .clip(shape)
            .background(color)
            .clickable(onClickLabel = stringResource(R.string.action_edit), onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        Text(memory.content, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                stringResource(memory.type.labelRes()),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSecondaryContainer,
                modifier =
                    Modifier
                        .background(colors.secondaryContainer, PillShape)
                        .padding(horizontal = Spacing.s, vertical = Spacing.xxs)
            )
            if (memory.pinned) {
                Icon(
                    painterResource(R.drawable.ic_keep),
                    contentDescription = stringResource(R.string.threads_pinned),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                listOfNotNull(
                    stringResource(R.string.memory_sensitive).takeIf { memory.sensitive },
                    memory.dateText.ifEmpty { null }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MemoryRowActions(memory: MemoryUi, actions: MemoryActions, onDone: () -> Unit) {
    @Composable
    fun action(label: Int, icon: Int, onClick: () -> Unit) = TextButton(
        onClick = {
            onDone()
            onClick()
        }
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(label), Modifier.padding(start = Spacing.m).weight(1f))
    }
    Column {
        if (memory.sourceConversationId != null) {
            action(R.string.memory_why, R.drawable.ic_forum) {
                actions.onOpenSource(memory.sourceConversationId, memory.sourceMessageId)
            }
        } else {
            Text(
                stringResource(R.string.memory_by_you),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s)
            )
        }
        if (!memory.archived) {
            if (memory.pinned) {
                action(R.string.thread_unpin, R.drawable.ic_keep_off) { actions.onPin(memory.id, false) }
            } else {
                action(R.string.memory_pin, R.drawable.ic_keep) { actions.onPin(memory.id, true) }
            }
        }
        if (memory.archived) {
            action(R.string.memory_unarchive, R.drawable.ic_unarchive) { actions.onArchive(memory.id, false) }
        } else {
            action(R.string.memory_archive, R.drawable.ic_archive) { actions.onArchive(memory.id, true) }
        }
        action(R.string.action_delete, R.drawable.ic_delete) { actions.onDelete(memory.id) }
    }
}
