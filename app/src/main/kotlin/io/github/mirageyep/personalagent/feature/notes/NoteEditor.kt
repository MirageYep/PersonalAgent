package io.github.mirageyep.personalagent.feature.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Note

@Composable
fun NoteEditorSheet(note: Note?, actions: NotesActions, onDismiss: () -> Unit) {
    CupcakeSheet(onDismiss) { close ->
        NoteEditorContent(
            note = note,
            onSave = { title, body ->
                actions.onSave(note?.id, title, body)
                close()
            },
            onDelete = {
                note?.let { actions.onDelete(it.id) }
                close()
            },
            onOpenChat = note?.sourceConversationId?.let { chat ->
                {
                    close()
                    actions.onOpenChat(chat)
                }
            }
        )
    }
}

/** The editor itself, stateless apart from the text being typed (tested as content: DEC-009). */
@Composable
fun NoteEditorContent(
    note: Note?,
    onSave: (title: String, body: String) -> Unit,
    onDelete: () -> Unit,
    onOpenChat: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var title by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var body by rememberSaveable { mutableStateOf(note?.body.orEmpty()) }
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        SheetTitle(stringResource(if (note == null) R.string.notes_add else R.string.note_edit))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(Note.MAX_TITLE_CHARS) },
            label = { Text(stringResource(R.string.note_title)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = body,
            onValueChange = { body = it.take(Note.MAX_BODY_CHARS) },
            label = { Text(stringResource(R.string.note_text)) },
            minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (note != null) {
                TextButton(onClick = onDelete) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(stringResource(R.string.action_delete), Modifier.padding(start = Spacing.s))
                }
            }
            if (onOpenChat != null) {
                TextButton(onClick = onOpenChat) { Text(stringResource(R.string.note_open_chat)) }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { onSave(title, body) }, enabled = title.isNotBlank() || body.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}
