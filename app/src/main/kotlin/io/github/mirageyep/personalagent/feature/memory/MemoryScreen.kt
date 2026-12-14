package io.github.mirageyep.personalagent.feature.memory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.MemoryType
import kotlinx.coroutines.launch

data class MemoryUiState(
    val loading: Boolean = false,
    val learning: Boolean = true,
    /** "Alex · he/him · Berlin", or null when nothing is filled in. */
    val aboutYou: String? = null,
    val review: List<MemoryUi> = emptyList(),
    val filter: MemoryFilter = MemoryFilter(),
    val shown: List<MemoryUi> = emptyList(),
    val types: List<MemoryType> = emptyList(),
    val total: Int = 0,
    val archivedCount: Int = 0
)

class MemoryActions(
    val onOpenProfile: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenSource: (conversationId: String, messageId: String?) -> Unit = { _, _ -> },
    val onFilter: (MemoryFilter) -> Unit = {},
    val onAdd: (String, MemoryType) -> Unit = { _, _ -> },
    val onEdit: (id: String, text: String, type: MemoryType) -> Unit = { _, _, _ -> },
    val onPin: (id: String, pinned: Boolean) -> Unit = { _, _ -> },
    val onArchive: (id: String, archived: Boolean) -> Unit = { _, _ -> },
    val onDelete: (String) -> Unit = {},
    val onKeep: (String) -> Unit = {},
    val onDiscard: (String) -> Unit = {},
    val onResume: () -> Unit = {}
)

@Composable
fun MemoryRoute(
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSource: (conversationId: String, messageId: String?) -> Unit,
    viewModel: MemoryViewModel = hiltViewModel()
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undo = stringResource(R.string.action_undo)
    val deleted = stringResource(R.string.memory_deleted)
    val archivedText = stringResource(R.string.memory_archived)
    val state =
        remember(data, context) {
            val p = data.profile
            MemoryUiState(
                loading = data.loading,
                learning = data.learning,
                aboutYou =
                    listOf(p.preferredName, p.pronouns, p.occupation, p.location)
                        .filterNot { it.isNullOrBlank() }.joinToString(" · ").ifEmpty { null },
                review = data.review.map { (m, replaces) -> m.toUi(context, replaces) },
                filter = data.filter,
                shown = data.shown.map { it.toUi(context) },
                types = data.types,
                total = data.total,
                archivedCount = data.archivedCount
            )
        }

    fun undoable(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }
    MemoryScreen(
        state = state,
        snackbar = snackbar,
        actions =
            MemoryActions(
                onOpenProfile = onOpenProfile,
                onOpenSettings = onOpenSettings,
                onOpenSource = onOpenSource,
                onFilter = viewModel::setFilter,
                onAdd = { text, type -> viewModel.add(text, type) },
                onEdit = { id, text, type -> viewModel.edit(id, text, type) },
                onPin = { id, pinned -> viewModel.setPinned(id, pinned) },
                onArchive = { id, archive ->
                    viewModel.setArchived(id, archive)
                    if (archive) undoable(archivedText) { viewModel.setArchived(id, false) }
                },
                onDelete = { id -> viewModel.delete(id) { undoable(deleted) { viewModel.restore(it) } } },
                onKeep = { viewModel.approve(it) },
                onDiscard = { viewModel.reject(it) },
                onResume = { viewModel.resumeLearning() }
            )
    )
}

/** Everything the app remembers about the user, all of it editable. */
@Composable
fun MemoryScreen(
    state: MemoryUiState,
    actions: MemoryActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MemoryUi?>(null) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PaTopBar(
                title = stringResource(R.string.nav_memory),
                actions = {
                    IconButton(onClick = actions.onOpenSettings) {
                        Icon(
                            painterResource(R.drawable.ic_tune),
                            contentDescription = stringResource(R.string.memory_settings_title)
                        )
                    }
                    IconButton(onClick = { adding = true }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.memory_add))
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) return@Scaffold
        val row = Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!state.learning) item(key = "paused") { PausedBanner(actions.onResume, row) }
            item(key = "about") {
                ListRow(
                    title = stringResource(R.string.profile_title),
                    supporting = state.aboutYou ?: stringResource(R.string.profile_empty),
                    leadingIcon = R.drawable.ic_person,
                    trailing = {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = actions.onOpenProfile,
                    modifier = row
                )
            }
            if (state.review.isNotEmpty()) {
                item(key = "review-header") { Header(stringResource(R.string.memory_review), row) }
                items(state.review, key = { it.id }) { ReviewCard(it, actions, row.animateItem()) }
            }
            if (state.total == 0 && state.archivedCount == 0) {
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
            item(key = "filters") { Filters(state, actions.onFilter, row) }
            if (state.shown.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.memory_none_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = row.padding(Spacing.screenCompact)
                    )
                }
            }
            val (pinned, others) = state.shown.partition { it.pinned && !state.filter.archived }
            if (pinned.isNotEmpty()) {
                item(key = "pinned-header") { Header(stringResource(R.string.threads_pinned), row) }
                items(pinned, key = { it.id }) { MemoryRow(it, row.animateItem()) { editing = it } }
                if (others.isNotEmpty()) {
                    item(key = "other-header") { Header(stringResource(R.string.memory_others), row) }
                }
            }
            items(others, key = { it.id }) { MemoryRow(it, row.animateItem()) { editing = it } }
        }
    }
    if (adding) MemoryEditorSheet(null, actions.onAdd, { adding = false })
    editing?.let { memory ->
        MemoryEditorSheet(
            memory = memory,
            onSave = { text, type -> actions.onEdit(memory.id, text, type) },
            onDismiss = { editing = null }
        ) {
            MemoryRowActions(memory, actions) { editing = null }
        }
    }
}

@Composable
private fun Header(text: String, modifier: Modifier) =
    SectionHeader(text, modifier.padding(horizontal = Spacing.screenCompact))

@Composable
private fun PausedBanner(onResume: () -> Unit, modifier: Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.padding(horizontal = Spacing.screenCompact, vertical = Spacing.s)
    ) {
        Row(Modifier.padding(start = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.memory_paused),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = Spacing.m)
            )
            TextButton(onClick = onResume) { Text(stringResource(R.string.memory_resume)) }
        }
    }
}

@Composable
private fun ReviewCard(memory: MemoryUi, actions: MemoryActions, modifier: Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.padding(horizontal = Spacing.screenCompact, vertical = Spacing.xs)
    ) {
        Column(Modifier.padding(start = Spacing.l, end = Spacing.s, top = Spacing.m)) {
            Text(memory.content, style = MaterialTheme.typography.bodyLarge)
            if (memory.replaces != null) {
                Text(
                    stringResource(R.string.memory_replaces, memory.replaces),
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

@Composable
private fun Filters(state: MemoryUiState, onFilter: (MemoryFilter) -> Unit, modifier: Modifier) {
    val f = state.filter
    Column(modifier) {
        OutlinedTextField(
            value = f.query,
            onValueChange = { onFilter(f.copy(query = it)) },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            placeholder = { Text(stringResource(R.string.memory_search)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon =
                if (f.query.isEmpty()) {
                    null
                } else {
                    {
                        IconButton(onClick = { onFilter(f.copy(query = "")) }) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.threads_search_clear)
                            )
                        }
                    }
                },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screenCompact, vertical = Spacing.xs)
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.screenCompact),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            FilterChip(
                selected = f.type == null && !f.archived,
                onClick = { onFilter(f.copy(type = null, archived = false)) },
                label = { Text(stringResource(R.string.memory_filter_all)) }
            )
            if (state.types.size > 1) {
                state.types.forEach { type ->
                    FilterChip(
                        selected = f.type == type && !f.archived,
                        onClick = { onFilter(f.copy(type = type, archived = false)) },
                        label = { Text(stringResource(type.labelRes())) }
                    )
                }
            }
            if (state.archivedCount > 0) {
                FilterChip(
                    selected = f.archived,
                    onClick = { onFilter(f.copy(type = null, archived = true)) },
                    label = { Text(stringResource(R.string.threads_archived)) }
                )
            }
        }
    }
}

@Composable
private fun MemoryRow(memory: MemoryUi, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clickable(onClickLabel = stringResource(R.string.action_edit), onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.screenCompact, vertical = Spacing.s),
        verticalArrangement = Arrangement.Center
    ) {
        Text(memory.content, style = MaterialTheme.typography.bodyLarge)
        Text(
            listOfNotNull(
                stringResource(memory.type.labelRes()),
                stringResource(R.string.memory_sensitive).takeIf { memory.sensitive },
                memory.dateText.ifEmpty { null }
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
