package io.github.mirageyep.personalagent.feature.chat

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BreathingIndicator
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.CodeTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.markdown.MarkdownMessage
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.CommandRisk
import io.github.mirageyep.personalagent.domain.tools.DiffLine
import io.github.mirageyep.personalagent.domain.tools.DiffResult
import io.github.mirageyep.personalagent.domain.tools.ToolBlock
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.UrlRisk
import io.github.mirageyep.personalagent.feature.tasks.repeatText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What tool cards need besides the reply: live reminder states and the actions on cards. */
data class ToolCardState(
    /** The chat's reminders by id, as they are now. */
    val reminders: Map<String, Reminder> = emptyMap(),
    val notificationsOn: Boolean = true,
    val onCancelReminder: (String) -> Unit = {},
    val onAllowNotifications: () -> Unit = {},
    /** Null while there is no Notes page to open. */
    val onOpenNote: ((String) -> Unit)? = null
)

/** A reply that used tools: its text, thoughts, searches and tool calls in the order they happened. */
@Composable
internal fun ReplyBlocks(
    message: ChatMessageUi,
    showThinking: Boolean,
    textScale: Float,
    now: () -> Long,
    onDecide: (callId: String, ApprovalDecision) -> Unit,
    cards: ToolCardState = ToolCardState()
) {
    val lastText = message.blocks.lastOrNull { it is ReplyBlock.Text }?.key
    for (block in message.blocks) {
        when (block) {
            is ReplyBlock.Text ->
                MarkdownMessage(
                    block.text,
                    streaming = message.streaming && block.key == lastText,
                    textScale = textScale
                )

            is ReplyBlock.Thinking -> if (showThinking) ThoughtsBlock(block, textScale)

            is ReplyBlock.Tool ->
                if (block.tool.state == ToolState.WAITING && block.tool.preview != null) {
                    ApprovalCard(block.tool, block.tool.preview, onDecide)
                } else {
                    ToolCard(block.tool, now, cards)
                }

            is ReplyBlock.WebSearch -> WebSearchCard(block)
        }
    }
}

/** The queries of one or more searches and the sources they found; each source opens in the browser. */
@Composable
private fun WebSearchCard(block: ReplyBlock.WebSearch) {
    var open by rememberSaveable(block.key) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val canOpen = !block.running && (block.sources.isNotEmpty() || block.errorCode != null)
    val openState = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier =
                    Modifier
                        .then(
                            if (canOpen) {
                                Modifier
                                    .semantics { stateDescription = openState }
                                    .clickable(role = Role.Button) { open = !open }
                            } else {
                                Modifier
                            }
                        )
                        .heightIn(min = Spacing.minTouchTarget)
                        .padding(horizontal = Spacing.m, vertical = Spacing.xs)
            ) {
                Icon(
                    painterResource(R.drawable.ic_travel_explore),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (block.running) R.string.web_search_running else R.string.web_search_done),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (query in block.queries) {
                        Text(
                            "“$query”",
                            style = CodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                when {
                    block.running -> BreathingIndicator(size = 10.dp)

                    block.errorCode != null && block.sources.isEmpty() ->
                        StatusPill(Status.Error, stringResource(R.string.web_search_failed))

                    else ->
                        StatusPill(
                            Status.Ok,
                            pluralStringResource(R.plurals.web_search_sources, block.sources.size, block.sources.size)
                        )
                }
            }
            AnimatedVisibility(open && canOpen) {
                Column(Modifier.fillMaxWidth().padding(bottom = Spacing.xs)) {
                    block.errorCode?.let { code ->
                        Text(
                            stringResource(searchErrorText(code)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs)
                        )
                    }
                    for (source in block.sources) {
                        val label = stringResource(R.string.web_search_open, source.title.ifBlank { source.url })
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button, onClickLabel = label) {
                                        if (source.url.startsWith("https://") || source.url.startsWith("http://")) {
                                            runCatching { uriHandler.openUri(source.url) }
                                        }
                                    }
                                    .heightIn(min = Spacing.minTouchTarget)
                                    .padding(horizontal = Spacing.m, vertical = Spacing.xs)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    source.title.ifBlank { source.url },
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(domainOf(source.url), source.pageAge).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                painterResource(R.drawable.ic_open_in_new),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun domainOf(url: String): String? = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()

private fun searchErrorText(code: String): Int = when (code) {
    "too_many_requests" -> R.string.web_search_error_rate
    "max_uses_exceeded" -> R.string.web_search_error_limit
    "invalid_tool_input", "query_too_long" -> R.string.web_search_error_query
    else -> R.string.web_search_error_unavailable
}

@Composable
private fun ThoughtsBlock(block: ReplyBlock.Thinking, textScale: Float) {
    var open by rememberSaveable(block.key) { mutableStateOf(false) }
    Expander(stringResource(R.string.tool_thoughts), open, { open = !open })
    AnimatedVisibility(open) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            MarkdownMessage(
                block.text,
                textScale = textScale,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Spacing.m)
            )
        }
    }
}

@Composable
private fun Expander(label: String, open: Boolean, onToggle: () -> Unit) {
    val openState = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier =
            Modifier
                .semantics { stateDescription = openState }
                .clickable(role = Role.Button, onClick = onToggle)
                .heightIn(min = Spacing.minTouchTarget)
                .padding(end = Spacing.s)
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp).rotate(if (open) 90f else 0f)
        )
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun toolIcon(name: String): Int = when (name) {
    CodingTools.LIST_DIR -> R.drawable.ic_folder_open
    CodingTools.READ_FILE -> R.drawable.ic_description
    CodingTools.SEARCH_TEXT, EverydayTools.SEARCH_NOTES -> R.drawable.ic_search
    CodingTools.EDIT_FILE, CodingTools.WRITE_FILE -> R.drawable.ic_edit_document
    EverydayTools.GET_TIME -> R.drawable.ic_schedule
    EverydayTools.WEB_FETCH -> R.drawable.ic_public
    EverydayTools.SAVE_NOTE -> R.drawable.ic_sticky_note_2
    EverydayTools.CREATE_REMINDER -> R.drawable.ic_alarm
    EverydayTools.REMEMBER -> R.drawable.ic_neurology
    else -> R.drawable.ic_terminal
}

internal fun toolLabel(name: String): Int = when (name) {
    CodingTools.LIST_DIR -> R.string.tool_list_dir
    CodingTools.READ_FILE -> R.string.tool_read_file
    CodingTools.SEARCH_TEXT -> R.string.tool_search_text
    CodingTools.EDIT_FILE -> R.string.tool_edit_file
    CodingTools.WRITE_FILE -> R.string.tool_write_file
    EverydayTools.GET_TIME -> R.string.tool_get_time
    EverydayTools.WEB_FETCH -> R.string.tool_web_fetch
    EverydayTools.SEARCH_NOTES -> R.string.tool_search_notes
    EverydayTools.SAVE_NOTE -> R.string.tool_save_note
    EverydayTools.CREATE_REMINDER -> R.string.tool_create_reminder
    EverydayTools.REMEMBER -> R.string.tool_remember
    else -> R.string.tool_run_shell
}

/** A call that is done, running, waiting its turn or was never run. Tapping shows what the model got back. */
@Composable
private fun ToolCard(tool: ToolUi, now: () -> Long, cards: ToolCardState = ToolCardState()) {
    var open by rememberSaveable(tool.callId) { mutableStateOf(false) }
    val label = stringResource(toolLabel(tool.name))
    val canOpen = tool.output != null
    val openState = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier =
                    Modifier
                        .then(
                            if (canOpen) {
                                Modifier
                                    .semantics { stateDescription = openState }
                                    .clickable(role = Role.Button) { open = !open }
                            } else {
                                Modifier
                            }
                        )
                        .heightIn(min = Spacing.minTouchTarget)
                        .padding(horizontal = Spacing.m, vertical = Spacing.xs)
            ) {
                Icon(
                    painterResource(toolIcon(tool.name)),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Column(Modifier.weight(1f)) {
                    val repeat = cards.reminders[tool.itemId]?.recurrence
                    Text(
                        if (repeat == null) label else "$label · ${repeatText(repeat)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (tool.target.isNotEmpty()) {
                        Text(
                            tool.target,
                            style = CodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                ToolStatus(tool, now, cards)
            }
            CardActions(tool, cards)
            AnimatedVisibility(open && canOpen) { ToolOutput(tool.output.orEmpty()) }
        }
    }
}

/** Cancel a reminder, ask for notifications, open a saved note. */
@Composable
private fun CardActions(tool: ToolUi, cards: ToolCardState) {
    if (tool.state != ToolState.DONE || tool.status != ToolRunStatus.OK) return
    val id = tool.itemId ?: return
    val reminder = if (tool.name == EverydayTools.CREATE_REMINDER) cards.reminders[id]?.status else null
    val showCancel = reminder == ReminderStatus.PENDING
    val showAllow = reminder != null && !cards.notificationsOn &&
        (reminder == ReminderStatus.PENDING || reminder == ReminderStatus.MISSED)
    val openNote = cards.onOpenNote?.takeIf { tool.name == EverydayTools.SAVE_NOTE }
    if (!showCancel && !showAllow && openNote == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.fillMaxWidth().padding(start = Spacing.s, end = Spacing.s, bottom = Spacing.xs)
    ) {
        if (showCancel) {
            TextButton(onClick = {
                cards.onCancelReminder(id)
            }) { Text(stringResource(R.string.reminder_cancel)) }
        }
        if (showAllow) {
            TextButton(onClick = cards.onAllowNotifications) {
                Text(stringResource(R.string.notifications_allow))
            }
        }
        if (openNote != null) TextButton(onClick = { openNote(id) }) { Text(stringResource(R.string.note_open)) }
    }
}

@Composable
private fun ToolStatus(tool: ToolUi, now: () -> Long, cards: ToolCardState = ToolCardState()) {
    when (tool.state) {
        ToolState.PREPARING -> StatusPill(Status.Neutral, stringResource(R.string.tool_preparing))

        ToolState.WAITING -> StatusPill(Status.Warning, stringResource(R.string.tool_waiting))

        ToolState.RUNNING -> {
            var seconds by remember { mutableLongStateOf(0L) }
            LaunchedEffect(tool.since) {
                while (true) {
                    seconds = ((now() - (tool.since ?: now())) / 1_000).coerceAtLeast(0)
                    delay(1_000)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                BreathingIndicator(size = 10.dp)
                Text(
                    stringResource(R.string.tool_running, seconds.toInt()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ToolState.NOT_RUN -> StatusPill(Status.Neutral, stringResource(R.string.tool_not_run))

        ToolState.DONE -> {
            val (status, text) = outcomeStatus(tool, cards) ?: doneStatus(tool)
            StatusPill(status, text)
        }
    }
}

/** What an everyday tool did (PLAN §9.3.12), or null for the general status. */
@Composable
private fun outcomeStatus(tool: ToolUi, cards: ToolCardState): Pair<Status, String>? {
    if (tool.status != ToolRunStatus.OK) return null
    return when (tool.outcome) {
        "saved" -> Status.Ok to stringResource(R.string.tool_outcome_saved)

        "appended", "replaced" -> Status.Ok to stringResource(R.string.tool_outcome_updated)

        "found" ->
            if ((tool.count ?: 0) == 0) {
                Status.Neutral to stringResource(R.string.tool_outcome_none_found)
            } else {
                Status.Ok to pluralStringResource(R.plurals.tool_outcome_found, tool.count ?: 0, tool.count ?: 0)
            }

        "remembered" -> Status.Ok to stringResource(R.string.tool_outcome_remembered)

        "pending_review" -> Status.Warning to stringResource(R.string.tool_outcome_review)

        "known" -> Status.Neutral to stringResource(R.string.tool_outcome_known)

        "declined", "forgotten", "sensitive" -> Status.Neutral to stringResource(R.string.tool_outcome_not_saved)

        "set" ->
            when (cards.reminders[tool.itemId]?.status) {
                ReminderStatus.CANCELLED -> Status.Neutral to stringResource(R.string.reminder_status_cancelled)

                ReminderStatus.MISSED -> Status.Warning to stringResource(R.string.reminder_missed)

                ReminderStatus.FIRED -> Status.Ok to stringResource(R.string.tool_done)

                else ->
                    Status.Ok to
                        (
                            (cards.reminders[tool.itemId]?.dueAt ?: tool.dueAt)?.let { shortTime(it) }
                                ?: stringResource(R.string.tool_done)
                            )
            }

        else -> null
    }
}

/** "Tue 18:00" in the phone's zone. */
private fun shortTime(atMillis: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("EEE HH:mm", java.util.Locale.getDefault())
        .format(java.time.Instant.ofEpochMilli(atMillis).atZone(java.time.ZoneId.systemDefault()))

@Composable
private fun doneStatus(tool: ToolUi): Pair<Status, String> = when (tool.status) {
    ToolRunStatus.OK ->
        when {
            tool.exitCode != null ->
                (if (tool.exitCode == 0) Status.Ok else Status.Error) to
                    stringResource(R.string.tool_exit, tool.exitCode)

            tool.added != null && tool.removed != null ->
                Status.Ok to stringResource(R.string.tool_changes, tool.added, tool.removed)

            else -> Status.Ok to stringResource(R.string.tool_done)
        }

    ToolRunStatus.TIMED_OUT -> Status.Error to stringResource(R.string.tool_timed_out)

    ToolRunStatus.DENIED -> Status.Warning to stringResource(R.string.tool_denied)

    ToolRunStatus.UNKNOWN, ToolRunStatus.RUNNING -> Status.Warning to stringResource(R.string.tool_unknown)

    ToolRunStatus.CANCELLED -> Status.Neutral to stringResource(R.string.tool_stopped)

    ToolRunStatus.SKIPPED -> Status.Neutral to stringResource(R.string.tool_skipped)

    ToolRunStatus.NOT_RUN -> Status.Neutral to stringResource(R.string.tool_not_run)

    ToolRunStatus.ERROR, null -> Status.Error to stringResource(R.string.tool_failed)
}

/** Plain, selectable monospace text: tool output is data, never Markdown or links. */
@Composable
private fun ToolOutput(output: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var all by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = Spacing.m, end = Spacing.xs, bottom = Spacing.s)) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (all) Modifier else Modifier.heightIn(max = 320.dp))
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
        ) {
            SelectionContainer {
                Text(output, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurface, softWrap = false)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!all && output.lines().size > 16) {
                TextButton(onClick = { all = true }) { Text(stringResource(R.string.tool_show_all)) }
            }
            Box(Modifier.weight(1f))
            IconButton(
                onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Cupcake", output))) }
                }
            ) {
                Icon(
                    painterResource(R.drawable.ic_content_copy),
                    contentDescription = stringResource(R.string.tool_copy_output)
                )
            }
        }
    }
}

/** Shows exactly what will run or be written, and asks. */
@Composable
private fun ApprovalCard(tool: ToolUi, preview: ToolPreview, onDecide: (String, ApprovalDecision) -> Unit) {
    var always by rememberSaveable(tool.callId) { mutableStateOf(false) }
    val label = stringResource(toolLabel(tool.name))
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Icon(painterResource(toolIcon(tool.name)), contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(
                        when (preview) {
                            is ToolPreview.Command -> R.string.tool_approve_run

                            is ToolPreview.FileChange ->
                                if (preview.newFile) R.string.tool_approve_create else R.string.tool_approve_edit

                            is ToolPreview.Read -> R.string.tool_approve_read

                            is ToolPreview.NoteChange ->
                                if (preview.noteId ==
                                    null
                                ) {
                                    R.string.tool_approve_note_new
                                } else {
                                    R.string.tool_approve_note_change
                                }

                            is ToolPreview.MemoryChange -> R.string.tool_approve_memory

                            is ToolPreview.Web -> R.string.tool_approve_web

                            is ToolPreview.ReminderChange -> R.string.tool_approve_reminder
                        }
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            when (preview) {
                is ToolPreview.Command -> {
                    CodeBox(preview.command)
                    Text(
                        stringResource(R.string.tool_approve_where, preview.workdir, preview.timeoutSec),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Risks(preview.risks)
                }

                is ToolPreview.FileChange -> {
                    Text(preview.path, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DiffView(preview.diff, preview.newFile, preview.lines)
                    Risks(preview.risks)
                }

                is ToolPreview.Read -> CodeBox(preview.path)

                is ToolPreview.NoteChange -> {
                    Text(preview.title, style = MaterialTheme.typography.bodyMedium)
                    CodeBox(preview.text)
                    Risks(preview.risks)
                }

                is ToolPreview.MemoryChange -> CodeBox(preview.content)

                is ToolPreview.ReminderChange -> {
                    Text(preview.text, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        listOfNotNull(reminderTime(preview.dueAt, preview.zone), preview.repeat?.let { repeatText(it) })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Risks(preview.risks)
                }

                is ToolPreview.Web -> {
                    CodeBox(preview.url)
                    Text(
                        stringResource(
                            if (preview.cached) R.string.tool_web_cached else R.string.tool_approve_web_where
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    UrlRisks(preview.risks)
                }
            }
            val reason = tool.askReason
            if (reason != null) {
                // Asked for a reason: allowed once only, so there is nothing to tick.
                Text(
                    stringResource(
                        when (reason) {
                            AskReason.WEB_CONTENT -> R.string.tool_reason_web
                            AskReason.LOOKS_SECRET -> R.string.tool_reason_secret
                            AskReason.NEW_ADDRESS -> R.string.tool_reason_new_address
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = always, role = Role.Checkbox, onValueChange = { always = it })
                            .heightIn(min = Spacing.minTouchTarget)
                ) {
                    Checkbox(checked = always, onCheckedChange = null)
                    Text(
                        stringResource(R.string.tool_dont_ask, label),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = Spacing.s)
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End)) {
                TextButton(onClick = { onDecide(tool.callId, ApprovalDecision.DENY) }) {
                    Text(stringResource(R.string.tool_deny))
                }
                Button(
                    onClick = {
                        onDecide(
                            tool.callId,
                            if (always && tool.askReason == null) {
                                ApprovalDecision.ALLOW_IN_THREAD
                            } else {
                                ApprovalDecision.ALLOW_ONCE
                            }
                        )
                    }
                ) { Text(stringResource(R.string.tool_allow)) }
            }
        }
    }
}

@Composable
private fun CodeBox(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            Modifier.heightIn(
                max = 240.dp
            ).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())
        ) {
            SelectionContainer {
                Text(text, style = CodeTextStyle, softWrap = false, modifier = Modifier.padding(Spacing.m))
            }
        }
    }
}

@Composable
private fun Risks(risks: Set<CommandRisk>) {
    if (risks.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        for (risk in CommandRisk.entries.filter { it in risks }) {
            StatusPill(
                if (risk == CommandRisk.SECRET || risk == CommandRisk.DELETES) Status.Error else Status.Warning,
                stringResource(
                    when (risk) {
                        CommandRisk.DELETES -> R.string.tool_risk_deletes
                        CommandRisk.INSTALLS -> R.string.tool_risk_installs
                        CommandRisk.NETWORK -> R.string.tool_risk_network
                        CommandRisk.SECRET -> R.string.tool_risk_secret
                    }
                )
            )
        }
    }
}

/** "Tue 24 Dec, 18:00" in the phone's zone, with the zone the reminder was set in when it differs. */
internal fun reminderTime(dueAt: Long, zone: String): String {
    val here = java.time.ZoneId.systemDefault()
    val format = java.time.format.DateTimeFormatter.ofLocalizedDateTime(
        java.time.format.FormatStyle.MEDIUM,
        java.time.format.FormatStyle.SHORT
    )
    val instant = java.time.Instant.ofEpochMilli(dueAt)
    val local = format.format(instant.atZone(here))
    val other = runCatching { java.time.ZoneId.of(zone) }.getOrNull()?.takeIf { it.rules != here.rules }
    return if (other == null) local else "$local (${format.format(instant.atZone(other))}, ${other.id})"
}

@Composable
private fun UrlRisks(risks: Set<UrlRisk>) {
    if (risks.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        for (risk in UrlRisk.entries.filter { it in risks }) {
            StatusPill(
                Status.Warning,
                stringResource(
                    when (risk) {
                        UrlRisk.NOT_ENCRYPTED -> R.string.tool_risk_not_encrypted
                        UrlRisk.LOCAL_ADDRESS -> R.string.tool_risk_local
                        UrlRisk.SENDS_DATA -> R.string.tool_risk_sends_data
                        UrlRisk.NEW_ADDRESS -> R.string.tool_risk_new_address
                    }
                )
            )
        }
    }
}

/** Added and removed lines, each with a + or − in the gutter, so color is never the only signal. */
@Composable
private fun DiffView(diff: DiffResult, newFile: Boolean, lines: Int) {
    val notes = buildList {
        if (newFile) add(pluralStringResource(R.plurals.tool_new_file, lines, lines))
        if (!newFile) add(stringResource(R.string.tool_changes, diff.added, diff.removed))
        if (diff.crlf) add(stringResource(R.string.tool_crlf))
    }
    Text(
        notes.joinToString(" · "),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (diff.summaryOnly) {
        Text(
            stringResource(R.string.tool_diff_summary, diff.added, diff.removed),
            style = MaterialTheme.typography.bodySmall
        )
        return
    }
    val added = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    val removed = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints {
            val minWidth = maxWidth
            Box(
                Modifier.heightIn(
                    max = 360.dp
                ).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())
            ) {
                // As wide as the longest line and at least as wide as the box, so each row's color spans it.
                Column(Modifier.width(IntrinsicSize.Max).widthIn(min = minWidth).padding(vertical = Spacing.s)) {
                    diff.hunks.forEachIndexed { i, hunk ->
                        if (i > 0 || hunk.oldStart > 1) {
                            Text(
                                "@@ −${hunk.oldStart},${hunk.oldCount} +${hunk.newStart},${hunk.newCount} @@",
                                style = CodeTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Spacing.m)
                            )
                        }
                        for (line in hunk.lines) {
                            val (mark, color) =
                                when (line.kind) {
                                    DiffLine.Kind.ADDED -> "+" to added
                                    DiffLine.Kind.REMOVED -> "−" to removed
                                    DiffLine.Kind.CONTEXT -> " " to MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            Row(Modifier.fillMaxWidth().background(color).padding(horizontal = Spacing.m)) {
                                Text(mark, style = CodeTextStyle, modifier = Modifier.width(16.dp))
                                Text(line.text, style = CodeTextStyle, softWrap = false)
                            }
                        }
                    }
                    if (diff.truncated) {
                        Text(
                            stringResource(R.string.tool_diff_truncated),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs)
                        )
                    }
                }
            }
        }
    }
}

/** A slim row above the composer when tools are on but cannot run. */
@Composable
internal fun ToolsBanner(block: ToolBlock, onAction: (ToolBlock) -> Unit, modifier: Modifier = Modifier) {
    val text =
        stringResource(
            when (block) {
                ToolBlock.MODEL_HAS_NO_TOOLS -> R.string.tools_block_model
                ToolBlock.ALL_TOOLS_OFF -> R.string.tools_block_off
                ToolBlock.TERMUX_NOT_INSTALLED -> R.string.tools_block_not_installed
                ToolBlock.TERMUX_UNSUPPORTED -> R.string.tools_block_unsupported
                ToolBlock.TERMUX_TOO_OLD -> R.string.tools_block_too_old
                ToolBlock.TERMUX_PERMISSION -> R.string.tools_block_permission
            }
        )
    val action =
        stringResource(
            when (block) {
                ToolBlock.MODEL_HAS_NO_TOOLS -> R.string.model_chip_action
                ToolBlock.ALL_TOOLS_OFF -> R.string.tools_action_settings
                else -> R.string.tools_action_setup
            }
        )
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.xs).heightIn(min = Spacing.minTouchTarget)
        ) {
            Icon(
                painterResource(R.drawable.ic_terminal),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.s)
            )
            TextButton(onClick = { onAction(block) }) { Text(action) }
        }
    }
}
