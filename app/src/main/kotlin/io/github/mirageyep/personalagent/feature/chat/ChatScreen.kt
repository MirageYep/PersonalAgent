package io.github.mirageyep.personalagent.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.ModelChip
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.rememberFullSheetState
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.rememberLanPermissionRequest
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    conversationId: String,
    onBack: () -> Unit,
    onOpenProviders: () -> Unit,
    onEditProvider: (String) -> Unit,
    viewModel: ChatViewModel =
        hiltViewModel<ChatViewModel, ChatViewModel.Factory>(key = conversationId) { it.create(conversationId) }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var switching by rememberSaveable { mutableStateOf(false) }
    var retryAfterPermission by rememberSaveable { mutableStateOf<String?>(null) }
    val requestLan =
        rememberLanPermissionRequest { granted ->
            if (granted) retryAfterPermission?.let(viewModel::retry)
            retryAfterPermission = null
        }
    LaunchedEffect(state.missing) { if (state.missing) onBack() }

    ChatScreen(
        state = state,
        onBack = onBack,
        onSend = viewModel::send,
        onStop = viewModel::stop,
        onModelClick = { switching = true },
        onAction = { message, action ->
            when (action) {
                ErrorAction.RETRY -> viewModel.retry(message.id)

                ErrorAction.SWITCH_MODEL -> switching = true

                ErrorAction.EDIT_PROVIDER -> message.providerId?.let(onEditProvider)

                ErrorAction.ALLOW_LAN -> {
                    retryAfterPermission = message.id
                    requestLan()
                }
            }
        }
    )
    if (switching) {
        ModalBottomSheet(onDismissRequest = { switching = false }, sheetState = rememberFullSheetState()) {
            ModelSwitcherRoute(
                conversationId = conversationId,
                onDone = { switching = false },
                onManageProviders = {
                    switching = false
                    onOpenProviders()
                }
            )
        }
    }
}

/** One conversation: messages as a page of text, with the composer below. */
@Composable
fun ChatScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onModelClick: () -> Unit,
    onAction: (ChatMessageUi, ErrorAction) -> Unit,
    modifier: Modifier = Modifier,
    draft: TextFieldState = rememberTextFieldState()
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                PaTopBar(title = state.title, onBack = onBack)
                ModelChip(
                    modelName = state.modelName,
                    onClick = onModelClick,
                    modifier = Modifier.padding(start = Spacing.screenCompact)
                )
            }
        },
        bottomBar = {
            Box(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                contentAlignment = Alignment.Center
            ) {
                Composer(
                    state = draft,
                    onSend = {
                        onSend(draft.text.toString())
                        draft.clearText()
                    },
                    canSend = state.modelName != null,
                    generating = state.generating,
                    onStop = onStop,
                    enterToSend = state.enterToSend,
                    placeholder = stringResource(R.string.chat_composer_hint),
                    modifier =
                        Modifier
                            .widthIn(max = Spacing.contentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.m, vertical = Spacing.s)
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            MessageList(state, onAction)
            CompletionAnnouncer(state.generating)
        }
    }
}

@Composable
private fun MessageList(state: ChatUiState, onAction: (ChatMessageUi, ErrorAction) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Follow the stream until the user scrolls up; resume when they return to the end.
    var follow by rememberSaveable { mutableStateOf(true) }
    val detachOnScrollUp =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput) {
                        if (consumed.y > 0f) follow = false
                        if (available.y < 0f || (consumed.y < 0f && !list.canScrollForward)) follow = true
                    }
                    return Offset.Zero
                }
            }
        }
    val last = state.messages.lastOrNull()
    val end = state.messages.size // index of the trailing spacer
    LaunchedEffect(last?.id) { if (last != null && last.streaming) follow = true }
    val currentEnd by rememberUpdatedState(end)
    // Driven by layout rather than state: Markdown is parsed off the main thread, so the text grows a little later.
    LaunchedEffect(follow) {
        if (!follow) return@LaunchedEffect
        snapshotFlow { list.layoutInfo }.collect {
            if (!list.canScrollForward || list.isScrollInProgress) return@collect
            try {
                list.scrollToItem(currentEnd)
            } catch (e: CancellationException) {
                // A drag that starts now takes over the list; only stop if this effect itself was cancelled.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().nestedScroll(detachOnScrollUp),
            contentPadding = PaddingValues(horizontal = Spacing.screenCompact, vertical = Spacing.m),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.l)
        ) {
            items(state.messages, key = { it.id }, contentType = { it.fromUser }) { message ->
                Column(Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()) {
                    if (message.id == state.windowStartId) WindowDivider(Modifier.padding(bottom = Spacing.l))
                    if (message.fromUser) {
                        UserMessage(message, state.textScale)
                    } else {
                        AssistantMessage(
                            message = message,
                            showThinking = state.showThinking,
                            showUsage = state.showUsage,
                            textScale = state.textScale,
                            // Retrying an older reply would branch the thread; that comes with variants (Phase 6).
                            actionsEnabled = message.id == last?.id && !state.generating,
                            onAction = { onAction(message, it) }
                        )
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(1.dp)) }
        }
        AnimatedVisibility(
            visible = !follow && list.canScrollForward,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(Spacing.s)
        ) {
            SmallFloatingActionButton(
                onClick = {
                    follow = true
                    scope.launch { list.animateScrollToItem(end) }
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Icon(
                    painterResource(R.drawable.ic_arrow_downward),
                    contentDescription = stringResource(R.string.chat_jump_to_latest)
                )
            }
        }
    }
}

/** Tells screen readers once when a reply is done, instead of reading every token. */
@Composable
private fun CompletionAnnouncer(generating: Boolean) {
    val done = stringResource(R.string.chat_response_complete)
    var wasGenerating by remember { mutableStateOf(generating) }
    var announcement by remember { mutableStateOf("") }
    LaunchedEffect(generating) {
        announcement = if (wasGenerating && !generating) done else ""
        wasGenerating = generating
    }
    if (announcement.isNotEmpty()) {
        Box(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = announcement
            }
        )
    }
}
