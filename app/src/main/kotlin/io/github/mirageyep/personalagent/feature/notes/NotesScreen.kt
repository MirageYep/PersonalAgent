package io.github.mirageyep.personalagent.feature.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SearchField
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Note
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

class NotesActions(
    val onBack: () -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onSave: (id: String?, title: String, body: String) -> Unit = { _, _, _ -> },
    val onDelete: (String) -> Unit = {},
    val onOpenChat: (String) -> Unit = {}
)

@Composable
fun NotesRoute(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    /** A note to open at once, from a chat's card. */
    noteId: String? = null,
    viewModel: NotesViewModel = hiltViewModel()
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undo = stringResource(R.string.action_undo)
    val deleted = stringResource(R.string.note_deleted)
    var opened by remember { mutableStateOf<Note?>(null) }
    var openedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(noteId) {
        if (noteId != null && !openedOnce) {
            openedOnce = true
            opened = viewModel.get(noteId)
        }
    }
    NotesScreen(
        data = data,
        snackbar = snackbar,
        initiallyOpen = opened,
        actions =
            NotesActions(
                onBack = onBack,
                onSearch = viewModel::search,
                onSave = { id, title, body -> viewModel.save(id, title, body) },
                onDelete = { id ->
                    viewModel.delete(id) { note ->
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val result = snackbar.showSnackbar(deleted, undo, duration = SnackbarDuration.Long)
                            if (result == SnackbarResult.ActionPerformed) viewModel.restore(note)
                        }
                    }
                },
                onOpenChat = onOpenChat
            )
    )
}

/** Notes: a search field and one card per note; a card opens the editor, + adds a note. */
@Composable
fun NotesScreen(
    data: NotesData,
    actions: NotesActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    initiallyOpen: Note? = null
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by remember(initiallyOpen) { mutableStateOf(initiallyOpen) }
    // A sheet opens over a focused search field: without this, closing it brings the keyboard back over Undo.
    val focus = LocalFocusManager.current
    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)))
        },
        topBar = {
            PaTopBar(
                title = stringResource(R.string.notes_title),
                onBack = actions.onBack,
                actions = {
                    IconButton(onClick = {
                        focus.clearFocus()
                        adding = true
                    }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.notes_add))
                    }
                }
            )
        }
    ) { padding ->
        if (data.loading) return@Scaffold
        val row =
            Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth().padding(horizontal = Spacing.screenCompact)
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!data.any) {
                item(key = "empty") {
                    EmptyState(
                        icon = R.drawable.ic_sticky_note_2,
                        title = stringResource(R.string.notes_empty_title),
                        body = stringResource(R.string.notes_empty_body),
                        modifier = row.padding(top = Spacing.xxl)
                    )
                }
                return@LazyColumn
            }
            item(key = "search") {
                SearchField(
                    data.query,
                    actions.onSearch,
                    stringResource(R.string.notes_search),
                    row.padding(vertical = Spacing.xs)
                )
            }
            if (data.notes.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.notes_none_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = row.padding(vertical = Spacing.m)
                    )
                }
            }
            items(data.notes, key = { it.id }) { note ->
                NoteCard(note, row.animateItem()) {
                    focus.clearFocus()
                    editing = note
                }
            }
        }
    }
    if (adding) NoteEditorSheet(null, actions, onDismiss = { adding = false })
    editing?.let { note -> NoteEditorSheet(note, actions, onDismiss = { editing = null }) }
}

/** Title, two lines of text, then the date and where it came from on a quieter line. */
@Composable
private fun NoteCard(note: Note, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerLow)
            .clickable(onClickLabel = stringResource(R.string.action_edit), onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Text(note.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note.body.isNotBlank()) {
            Text(
                note.body.replace(Regex("\\s+"), " ").trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            listOfNotNull(
                noteDate(note.updatedAt),
                stringResource(R.string.note_from_chat).takeIf {
                    note.sourceConversationId !=
                        null
                }
            )
                .joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )
    }
}

internal fun noteDate(atMillis: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()))
