package io.github.mirageyep.personalagent.feature.chat

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.feature.voice.ReadingUi
import java.util.Locale

/** What can be done with one message. */
enum class MessageAction {
    COPY,
    COPY_MARKDOWN,
    SHARE,
    READ_ALOUD,
    STOP_READING,
    REMEMBER,
    EDIT,
    REGENERATE,
    DETAILS,
    DELETE
}

/** [canRemember] is off in incognito threads. */
fun ChatMessageUi.availableActions(
    generating: Boolean,
    canRemember: Boolean = true,
    reading: ReadingUi = ReadingUi()
): List<MessageAction> = buildList {
    if (text.isNotBlank()) add(MessageAction.COPY)
    if (text.isNotBlank() && !fromUser) add(MessageAction.COPY_MARKDOWN)
    if (text.isNotBlank()) add(MessageAction.SHARE)
    if (reading.possible && !fromUser && !streaming && text.isNotBlank()) {
        add(if (reading.id == id) MessageAction.STOP_READING else MessageAction.READ_ALOUD)
    }
    if (text.isNotBlank() && canRemember) add(MessageAction.REMEMBER)
    if (!generating) add(if (fromUser) MessageAction.EDIT else MessageAction.REGENERATE)
    if (!fromUser) add(MessageAction.DETAILS)
    if (!generating) add(MessageAction.DELETE)
}

internal fun MessageAction.labelRes(): Int = when (this) {
    MessageAction.COPY -> R.string.message_copy
    MessageAction.COPY_MARKDOWN -> R.string.message_copy_markdown
    MessageAction.SHARE -> R.string.message_share
    MessageAction.READ_ALOUD -> R.string.message_read
    MessageAction.STOP_READING -> R.string.message_read_stop
    MessageAction.REMEMBER -> R.string.message_remember
    MessageAction.EDIT -> R.string.action_edit
    MessageAction.REGENERATE -> R.string.message_regenerate
    MessageAction.DETAILS -> R.string.message_details
    MessageAction.DELETE -> R.string.action_delete
}

private fun MessageAction.iconRes(): Int = when (this) {
    MessageAction.COPY, MessageAction.COPY_MARKDOWN -> R.drawable.ic_content_copy
    MessageAction.SHARE -> R.drawable.ic_share
    MessageAction.READ_ALOUD -> R.drawable.ic_volume_up
    MessageAction.STOP_READING -> R.drawable.ic_stop
    MessageAction.REMEMBER -> R.drawable.ic_neurology
    MessageAction.EDIT -> R.drawable.ic_edit
    MessageAction.REGENERATE -> R.drawable.ic_refresh
    MessageAction.DETAILS -> R.drawable.ic_info
    MessageAction.DELETE -> R.drawable.ic_delete
}

@Composable
internal fun MessageMenu(
    expanded: Boolean,
    actions: List<MessageAction>,
    onDismiss: () -> Unit,
    onAction: (MessageAction) -> Unit
) {
    ActionMenu(expanded, onDismiss) {
        actions.forEach { action ->
            ActionItem(
                label = stringResource(action.labelRes()),
                onClick = {
                    onDismiss()
                    onAction(action)
                },
                icon = action.iconRes(),
                destructive = action == MessageAction.DELETE
            )
        }
    }
}

/** Variant switcher, quick actions and the overflow menu under a reply. */
@Composable
internal fun ReplyActions(
    message: ChatMessageUi,
    actions: List<MessageAction>,
    generating: Boolean,
    quickActions: Boolean,
    onVariant: (String) -> Unit,
    onAction: (MessageAction) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    // Lines the first icon up with the text; its touch target reaches into the margin.
    Row(Modifier.offset(x = (-15).dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        VariantSwitcher(message.variants, enabled = !generating, onVariant = onVariant)
        if (quickActions) {
            listOf(MessageAction.COPY, MessageAction.REGENERATE).filter { it in actions }.forEach {
                SmallAction(it.iconRes(), stringResource(it.labelRes())) { onAction(it) }
            }
        }
        Box {
            SmallAction(R.drawable.ic_more_vert, stringResource(R.string.message_more)) { menu = true }
            MessageMenu(menu, actions, { menu = false }, onAction)
        }
    }
}

/** "‹ 2/3 ›"; nothing when there is only one variant. */
@Composable
internal fun VariantSwitcher(variants: Variants, enabled: Boolean, onVariant: (String) -> Unit) {
    if (variants.count < 2) return
    val description = stringResource(R.string.variant_position, variants.index + 1, variants.count)
    Row(verticalAlignment = Alignment.CenterVertically) {
        SmallAction(
            R.drawable.ic_chevron_left,
            stringResource(R.string.variant_previous),
            enabled && variants.previousId != null
        ) { variants.previousId?.let(onVariant) }
        Text(
            "${variants.index + 1}/${variants.count}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = description }
        )
        SmallAction(
            R.drawable.ic_chevron_right,
            stringResource(R.string.variant_next),
            enabled && variants.nextId != null
        ) { variants.nextId?.let(onVariant) }
    }
}

@Composable
private fun SmallAction(icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            painterResource(icon),
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Everything known about how a reply was made. */
@Composable
internal fun MessageDetailsContent(message: ChatMessageUi, modifier: Modifier = Modifier) {
    val d = message.details ?: return
    val context = LocalContext.current
    val rows =
        buildList {
            add(R.string.details_model to message.modelName)
            add(R.string.details_model_id to d.modelId.takeIf { it != message.modelName })
            add(R.string.details_provider to d.providerName)
            add(
                R.string.details_time to
                    DateUtils.formatDateTime(
                        context,
                        d.createdAt,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR
                    )
            )
            add(R.string.details_input to message.inputTokens?.let(::grouped))
            add(R.string.details_output to message.outputTokens?.let(::grouped))
            add(R.string.details_cache_read to d.cacheReadTokens?.takeIf { it > 0 }?.let(::grouped))
            add(R.string.details_cache_write to d.cacheWriteTokens?.takeIf { it > 0 }?.let(::grouped))
            add(R.string.details_cache_write_long to d.cacheWrite1hTokens?.takeIf { it > 0 }?.let(::grouped))
            add(R.string.details_reasoning to d.reasoningTokens?.takeIf { it > 0 }?.let(::grouped))
            add(R.string.details_web_searches to message.webSearches?.toString())
            add(R.string.details_cost to message.costUsd?.let(CostCalculator::format))
            add(R.string.details_first_text to d.ttftMs?.let { seconds(it) })
            add(R.string.details_duration to d.durationMs?.let { seconds(it) })
            add(R.string.details_stop to message.stopReason?.let { stringResource(it.labelRes()) })
        }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl)) {
        SheetTitle(stringResource(R.string.message_details))
        rows.forEach { (label, value) ->
            if (value != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.l, vertical = Spacing.s)
                        .semantics(mergeDescendants = true) {}
                ) {
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.3f))
                }
            }
        }
    }
}

private fun grouped(n: Int) = String.format(Locale.getDefault(), "%,d", n)

@Composable
private fun seconds(ms: Long): String =
    stringResource(R.string.details_seconds, String.format(LocalConfiguration.current.locales[0], "%.1f", ms / 1_000.0))

private fun StopReason.labelRes() = when (this) {
    StopReason.END_TURN, StopReason.STOP_SEQUENCE -> R.string.stop_finished
    StopReason.MAX_TOKENS -> R.string.stop_max_tokens
    StopReason.TOOL_USE -> R.string.stop_tool
    StopReason.CONTENT_FILTER, StopReason.REFUSAL -> R.string.stop_refused
    StopReason.CANCELLED -> R.string.chat_stopped
    StopReason.UNKNOWN -> R.string.stop_unknown
    StopReason.PAUSED -> R.string.stop_paused
}
