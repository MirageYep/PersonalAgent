package io.github.mirageyep.personalagent.feature.memory

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.rememberFullSheetState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType

data class MemoryUi(
    val id: String,
    val content: String,
    val type: MemoryType = MemoryType.FACT,
    val dateText: String = "",
    val pinned: Boolean = false,
    val sensitive: Boolean = false,
    val archived: Boolean = false,
    /** For a proposed change: the statement it would replace. */
    val replaces: String? = null,
    /** The conversation and message it came from, while they exist. */
    val sourceConversationId: String? = null,
    val sourceMessageId: String? = null
)

fun Memory.toUi(context: Context, replaces: String? = null) = MemoryUi(
    id = id,
    content = content,
    type = type,
    dateText = DateUtils.getRelativeTimeSpanString(context, updatedAt).toString(),
    pinned = pinned,
    sensitive = sensitive,
    archived = status == MemoryStatus.ARCHIVED,
    replaces = replaces,
    sourceConversationId = sourceConversationId,
    sourceMessageId = sourceMessageId
)

internal fun MemoryType.labelRes() = when (this) {
    MemoryType.FACT -> R.string.memory_type_fact
    MemoryType.PREFERENCE -> R.string.memory_type_preference
    MemoryType.PERSON -> R.string.memory_type_person
    MemoryType.GOAL -> R.string.memory_type_goal
    MemoryType.EVENT -> R.string.memory_type_event
    MemoryType.INSTRUCTION -> R.string.memory_type_instruction
}

/** Writes or changes one memory. [onSave] gets the text and its kind. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryEditorSheet(
    memory: MemoryUi?,
    onSave: (String, MemoryType) -> Unit,
    onDismiss: () -> Unit,
    initialText: String = "",
    extra: @Composable () -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberFullSheetState()) {
        MemoryEditorContent(
            memory = memory,
            initialText = initialText,
            onSave = { text, type ->
                onSave(text, type)
                onDismiss()
            },
            extra = extra
        )
    }
}

@Composable
fun MemoryEditorContent(
    memory: MemoryUi?,
    onSave: (String, MemoryType) -> Unit,
    modifier: Modifier = Modifier,
    initialText: String = "",
    extra: @Composable () -> Unit = {}
) {
    var text by rememberSaveable { mutableStateOf(memory?.content ?: initialText) }
    var type by rememberSaveable { mutableStateOf(memory?.type ?: MemoryType.FACT) }
    val tooLong = text.trim().length > Memory.MAX_LENGTH
    Column(
        modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        Text(
            stringResource(if (memory == null) R.string.memory_add else R.string.memory_edit),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.memory_text_label)) },
            supportingText = {
                Text(
                    if (tooLong || text.length > Memory.MAX_LENGTH / 2) {
                        stringResource(R.string.memory_length, text.trim().length, Memory.MAX_LENGTH)
                    } else {
                        stringResource(R.string.memory_text_hint)
                    }
                )
            },
            isError = tooLong,
            minLines = 2,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            MemoryType.entries.forEach {
                FilterChip(
                    selected = type == it,
                    onClick = { type = it },
                    label = { Text(stringResource(it.labelRes())) }
                )
            }
        }
        if (type == MemoryType.INSTRUCTION) {
            Text(
                stringResource(R.string.memory_instruction_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(
            onClick = { onSave(text, type) },
            enabled = text.isNotBlank() && !tooLong,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.action_save)) }
        extra()
    }
}

/** What the app learned (or forgot) because of a message. */
data class RememberedUi(val eventId: String, val memoryId: String, val content: String, val kind: RememberedKind)

enum class RememberedKind { NEW, CHANGED, FORGOTTEN, TO_REVIEW }

class RememberedActions(
    val onUndo: (eventId: String) -> Unit = {},
    val onKeep: (memoryId: String) -> Unit = {},
    val onDiscard: (memoryId: String) -> Unit = {}
)

/** "Remembered: …" with Undo. Several changes fold into one line first. */
@Composable
fun RememberedItems(items: List<RememberedUi>, actions: RememberedActions, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        if (items.size > MAX_OPEN && !expanded) {
            TextButton(onClick = { expanded = true }) {
                MemoryIcon()
                Text(
                    pluralStringResource(R.plurals.remembered_several, items.size, items.size),
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = Spacing.s)
                )
            }
        } else {
            items.forEach { RememberedRow(it, actions) }
        }
    }
}

@Composable
private fun RememberedRow(item: RememberedUi, actions: RememberedActions) {
    val text =
        stringResource(
            when (item.kind) {
                RememberedKind.NEW -> R.string.remembered_new
                RememberedKind.CHANGED -> R.string.remembered_changed
                RememberedKind.FORGOTTEN -> R.string.remembered_forgotten
                RememberedKind.TO_REVIEW -> R.string.remembered_review
            },
            item.content
        )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MemoryIcon()
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = Spacing.s)
        )
        if (item.kind == RememberedKind.TO_REVIEW) {
            TextButton(onClick = { actions.onDiscard(item.memoryId) }) {
                Text(stringResource(R.string.memory_discard))
            }
            TextButton(onClick = { actions.onKeep(item.memoryId) }) { Text(stringResource(R.string.memory_keep)) }
        } else {
            TextButton(onClick = { actions.onUndo(item.eventId) }) { Text(stringResource(R.string.action_undo)) }
        }
    }
}

@Composable
internal fun MemoryIcon(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_neurology),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.tertiary,
        modifier = modifier.size(16.dp)
    )
}

/** The memories that were sent along for one reply. */
@Composable
fun UsedMemoriesContent(memories: List<MemoryUi>, onOpenMemory: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        Text(
            stringResource(R.string.memories_used_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            stringResource(R.string.memories_used_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        memories.forEach {
            Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
                MemoryIcon(Modifier.padding(top = 2.dp))
                Text(
                    it.content,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = Spacing.m)
                )
            }
        }
        TextButton(onClick = onOpenMemory) { Text(stringResource(R.string.memories_manage)) }
    }
}

private const val MAX_OPEN = 2
