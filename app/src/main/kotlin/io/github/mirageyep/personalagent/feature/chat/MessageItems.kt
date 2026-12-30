package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BreathingIndicator
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.MessageTextStyle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.UserBubbleShape
import io.github.mirageyep.personalagent.core.ui.compactTokens
import io.github.mirageyep.personalagent.core.ui.markdown.MarkdownMessage
import io.github.mirageyep.personalagent.core.ui.mediumDate
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.attachments.SentFiles
import io.github.mirageyep.personalagent.feature.attachments.Thumbnail
import io.github.mirageyep.personalagent.feature.memory.MemoryIcon
import io.github.mirageyep.personalagent.feature.memory.RememberedActions
import io.github.mirageyep.personalagent.feature.memory.RememberedItems
import io.github.mirageyep.personalagent.feature.reading.ReadingUi
import java.time.LocalDate
import kotlin.math.max

@Composable
private fun customActions(actions: List<MessageAction>, onAction: (MessageAction) -> Unit) = actions.map { a ->
    CustomAccessibilityAction(stringResource(a.labelRes())) {
        onAction(a)
        true
    }
}

/** Long press opens the menu; screen readers get the same actions as custom actions. */
@Composable
private fun Modifier.messageActions(
    actions: List<MessageAction>,
    onLongPress: () -> Unit,
    onAction: (MessageAction) -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val custom = customActions(actions, onAction)
    return this
        .semantics { customActions = custom }
        .pointerInput(Unit) {
            detectTapGestures(
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnLongPress()
                }
            )
        }
}

@Composable
internal fun UserMessage(
    message: ChatMessageUi,
    textScale: Float,
    generating: Boolean,
    canRemember: Boolean,
    onImage: (ImageUi) -> Unit,
    onFile: (TextFile) -> Unit,
    onVariant: (String) -> Unit,
    onAction: (MessageAction) -> Unit
) {
    val style = MessageTextStyle
    val actions = message.availableActions(generating, canRemember)
    var menu by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxBubble = maxWidth * 0.85f
        Column(
            Modifier.align(Alignment.CenterEnd),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            if (message.images.isNotEmpty()) UserImages(message.images, maxBubble, onImage)
            SentFiles(message.files, onFile)
            Box {
                if (message.taskId != null && message.text.isNotBlank()) {
                    TaskMessage(message, textScale, customActions(actions, onAction)) { menu = true }
                } else if (message.text.isNotBlank()) {
                    Surface(
                        shape = UserBubbleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.widthIn(max = maxBubble).messageActions(actions, { menu = true }, onAction)
                    ) {
                        Text(
                            message.text,
                            style =
                                style.copy(
                                    fontSize = style.fontSize * textScale,
                                    lineHeight = style.lineHeight * textScale
                                ),
                            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)
                        )
                    }
                } else {
                    // A message with only images has no bubble to press.
                    IconButton(onClick = { menu = true }) {
                        Icon(
                            painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.message_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                MessageMenu(menu, actions, { menu = false }, onAction)
            }
            VariantSwitcher(message.variants, enabled = !generating, onVariant = onVariant)
        }
    }
}

/** What a scheduled task sent: a quiet card, because the user did not say it. A tap shows the text. */
@Composable
private fun TaskMessage(
    message: ChatMessageUi,
    textScale: Float,
    custom: List<CustomAccessibilityAction>,
    onMenu: () -> Unit
) {
    var open by rememberSaveable(message.id) { mutableStateOf(false) }
    val openState = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MessageTextStyle
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = quiet
    ) {
        Column(
            Modifier
                .semantics {
                    stateDescription = openState
                    customActions = custom
                }
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.message_more),
                    onLongClick = onMenu,
                    onClick = { open = !open }
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier =
                    Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).padding(horizontal = Spacing.m)
            ) {
                Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, Modifier.size(18.dp))
                Text(
                    message.taskName?.let { stringResource(R.string.message_from_task, it) }
                        ?: stringResource(R.string.message_from_task_gone),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (open) 90f else 0f)
                )
            }
            if (open) {
                Text(
                    message.text,
                    style =
                        style.copy(
                            fontSize = style.fontSize * textScale,
                            lineHeight = style.lineHeight * textScale
                        ),
                    modifier = Modifier.padding(start = Spacing.m, end = Spacing.m, bottom = Spacing.m)
                )
            }
        }
    }
}

@Composable
private fun UserImages(images: List<ImageUi>, maxWidth: Dp, onImage: (ImageUi) -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val single = images.singleOrNull()?.takeIf { it.width > 0 && it.height > 0 }
    if (single != null) {
        // One picture keeps its shape, within reason.
        val ratio = (single.width.toFloat() / single.height).coerceIn(0.5f, 2f)
        val width = minOf(maxWidth, 240.dp * ratio, 240.dp)
        Thumbnail(
            single,
            stringResource(R.string.image_attached),
            Modifier.width(width).aspectRatio(ratio).clip(shape)
        ) { onImage(single) }
    } else {
        FlowRow(
            Modifier.widthIn(max = maxWidth),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            images.forEachIndexed { i, image ->
                Thumbnail(
                    image,
                    stringResource(R.string.image_number, i + 1),
                    Modifier.size(104.dp).clip(shape)
                ) { onImage(image) }
            }
        }
    }
}

@Composable
internal fun AssistantMessage(
    message: ChatMessageUi,
    showThinking: Boolean,
    showUsage: Boolean,
    textScale: Float,
    latest: Boolean,
    generating: Boolean,
    canRemember: Boolean,
    remembered: RememberedActions,
    onUsedMemories: () -> Unit,
    onError: (ErrorAction) -> Unit,
    onVariant: (String) -> Unit,
    onAction: (MessageAction) -> Unit,
    onDecide: (callId: String, ApprovalDecision) -> Unit = { _, _ -> },
    onContinue: () -> Unit = {},
    now: () -> Long = System::currentTimeMillis,
    cards: ToolCardState = ToolCardState(),
    reading: ReadingUi = ReadingUi()
) {
    var menu by remember { mutableStateOf(false) }
    val actions = message.availableActions(generating, canRemember, reading)
    val actionsEnabled = latest && !generating
    val longPress =
        if (message.streaming) Modifier else Modifier.messageActions(actions, { menu = true }, onAction)
    Column(Modifier.fillMaxWidth().then(longPress), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // Anchors the long-press menu to the top of the reply.
        MessageMenu(menu, actions, { menu = false }, onAction)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                if (message.streaming) {
                    BreathingIndicator(size = 12.dp)
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(6.dp)
                    ) {}
                }
            }
            Text(
                message.modelName ?: stringResource(R.string.app_name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val thinkingNow = message.streaming && message.text.isEmpty() && message.blocks.isEmpty()
        if (message.blocks.isNotEmpty()) {
            ReplyBlocks(message, showThinking, textScale, now, onDecide, cards)
        } else {
            when {
                showThinking && message.thinking.isNotEmpty() -> ThinkingBlock(message, thinkingNow, textScale)

                thinkingNow ->
                    Text(
                        stringResource(R.string.chat_thinking),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = Spacing.xs)
                    )
            }
            if (message.text.isNotEmpty()) {
                MarkdownMessage(message.text, streaming = message.streaming, textScale = textScale)
            }
        }
        message.stopNoteRes()?.let { Note(stringResource(it)) }
        message.paused?.let { reason ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note(
                    when (reason) {
                        PauseReason.STEP_LIMIT ->
                            pluralStringResource(R.plurals.chat_paused_steps, message.steps, message.steps)

                        PauseReason.SETUP -> stringResource(R.string.chat_paused_setup)
                    }
                )
                if (actionsEnabled && message.canContinue) {
                    TextButton(onClick = onContinue) { Text(stringResource(R.string.chat_continue)) }
                }
            }
        }
        when (message.status) {
            MessageStatus.ERROR -> ErrorCard(message, actionsEnabled, onError)

            MessageStatus.CANCELLED, MessageStatus.INTERRUPTED -> {
                val interrupted = message.status == MessageStatus.INTERRUPTED
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        if (interrupted) Status.Warning else Status.Neutral,
                        stringResource(if (interrupted) R.string.chat_interrupted else R.string.chat_stopped)
                    )
                    if (actionsEnabled && message.canContinue) {
                        TextButton(onClick = onContinue) { Text(stringResource(R.string.chat_continue)) }
                    }
                    if (actionsEnabled) {
                        TextButton(onClick = { onError(ErrorAction.RETRY) }) {
                            Text(stringResource(R.string.chat_retry))
                        }
                    }
                }
            }

            else -> Unit
        }
        if (!message.streaming) {
            if (message.usedMemories.isNotEmpty()) UsedMemoriesLink(message.usedMemories.size, onUsedMemories)
            // Side by side; the usage moves to its own line when there is no room.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                ReplyActions(
                    message = message,
                    actions = actions,
                    generating = generating,
                    quickActions = latest && message.status == MessageStatus.COMPLETE,
                    onVariant = onVariant,
                    onAction = onAction
                )
                if (showUsage) UsageLine(message)
            }
            RememberedItems(message.remembered, remembered)
        }
    }
}

@Composable
private fun UsedMemoriesLink(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(end = Spacing.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MemoryIcon()
        Text(
            pluralStringResource(R.plurals.memories_used, count, count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(start = Spacing.xs)
        )
    }
}

@Composable
private fun ThinkingBlock(message: ChatMessageUi, thinkingNow: Boolean, textScale: Float) {
    var open by rememberSaveable(message.id) { mutableStateOf(false) }
    val seconds = max(1, ((message.thinkingMs ?: 0) / 1_000).toInt())
    val label =
        if (thinkingNow) {
            stringResource(R.string.chat_thinking)
        } else {
            pluralStringResource(R.plurals.chat_thought_for, seconds, seconds)
        }
    val openState = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            modifier =
                Modifier
                    .clip(MaterialTheme.shapes.small)
                    .semantics { stateDescription = openState }
                    .clickable(role = Role.Button) { open = !open }
                    .heightIn(min = Spacing.minTouchTarget)
                    .padding(end = Spacing.s)
        ) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).rotate(if (open) 90f else 0f)
            )
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AnimatedVisibility(open) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.s)
            ) {
                MarkdownMessage(
                    message.thinking,
                    streaming = message.streaming,
                    textScale = textScale,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Spacing.m)
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: ChatMessageUi, actionsEnabled: Boolean, onAction: (ErrorAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs)
    ) {
        Column(Modifier.padding(start = Spacing.l, end = Spacing.l, top = Spacing.m, bottom = Spacing.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Icon(painterResource(R.drawable.ic_error), contentDescription = null, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(errorTextRes(message.errorCode)),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val detail = message.errorMessage?.takeIf { message.errorCode !in SelfExplanatory }
                    if (!detail.isNullOrBlank()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = Spacing.xs)
                        )
                    }
                }
            }
            if (actionsEnabled) {
                FlowRow(Modifier.padding(start = Spacing.l)) {
                    errorActions(message.errorCode, message.providerId != null, message.canContinue).forEach { action ->
                        TextButton(
                            onClick = { onAction(action) },
                            colors =
                                androidx.compose.material3.ButtonDefaults.textButtonColors(
                                    contentColor = colors.onErrorContainer
                                )
                        ) { Text(stringResource(action.labelRes())) }
                    }
                }
            } else {
                Box(Modifier.size(Spacing.s))
            }
        }
    }
}

/** Codes whose stored message only repeats the friendly text. */
private val SelfExplanatory = setOf("no_model", "missing_key", "lan_blocked", "blocked_url")

@Composable
private fun UsageLine(message: ChatMessageUi) {
    val input = message.inputTokens
    val output = message.outputTokens
    if (input == null && output == null) return
    val cost = message.costUsd?.let(CostCalculator::format)
    val cached = message.cachedTokens
    val tokens =
        if (cached != null) {
            stringResource(
                R.string.chat_usage_cached,
                compactTokens(input),
                compactTokens(cached),
                compactTokens(output)
            )
        } else {
            stringResource(R.string.chat_usage, compactTokens(input), compactTokens(output))
        }
    val spoken =
        if (cached != null) {
            stringResource(R.string.chat_usage_cached_cd, input ?: 0, cached, output ?: 0)
        } else {
            stringResource(R.string.chat_usage_cd, input ?: 0, output ?: 0)
        }
    val searches =
        message.webSearches?.let { pluralStringResource(R.plurals.chat_usage_searches, it, it) }
    Text(
        listOfNotNull(tokens, searches, cost).joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.clearAndSetSemantics {
                contentDescription = listOfNotNull(spoken, searches, cost).joinToString(", ")
            }
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.xs)
    )
}

@Composable
internal fun DayLine(day: LocalDate, modifier: Modifier = Modifier) = Text(
    mediumDate(day),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = modifier.fillMaxWidth().semantics { heading() }
)

/** Where the entries end that the model gets as a summary. A tap shows it. */
@Composable
internal fun SummaryDivider(onClick: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically
) {
    HorizontalDivider(Modifier.weight(1f))
    TextButton(onClick = onClick) {
        Text(stringResource(R.string.summary_divider), style = MaterialTheme.typography.labelSmall)
    }
    HorizontalDivider(Modifier.weight(1f))
}

@Composable
internal fun WindowDivider(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Text(
            stringResource(R.string.chat_window_divider),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(Modifier.weight(1f))
    }
}

private fun ChatMessageUi.stopNoteRes(): Int? = when {
    status != MessageStatus.COMPLETE -> null

    stopReason == StopReason.MAX_TOKENS -> R.string.chat_note_max_tokens

    stopReason == StopReason.REFUSAL || stopReason == StopReason.CONTENT_FILTER -> R.string.chat_note_refusal

    stopReason == StopReason.PAUSED -> R.string.chat_note_paused

    // A reply that used tools shows its pause or its cards instead.
    blocks.isNotEmpty() -> null

    text.isBlank() -> R.string.chat_note_empty

    else -> null
}
