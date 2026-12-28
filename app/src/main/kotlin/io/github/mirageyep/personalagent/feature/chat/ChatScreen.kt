package io.github.mirageyep.personalagent.feature.chat

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.Composer
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.OnKeyShortcut
import io.github.mirageyep.personalagent.core.ui.openVoiceSettings
import io.github.mirageyep.personalagent.core.ui.rememberLanPermissionRequest
import io.github.mirageyep.personalagent.core.ui.rememberNotificationPermissionRequest
import io.github.mirageyep.personalagent.core.ui.rememberTextExport
import io.github.mirageyep.personalagent.core.ui.shareText
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.memory.MemoryText
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.threads.MarkdownText
import io.github.mirageyep.personalagent.domain.tools.ToolBlock
import io.github.mirageyep.personalagent.feature.attachments.AttachmentStrip
import io.github.mirageyep.personalagent.feature.attachments.FileSheet
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.attachments.ImageViewer
import io.github.mirageyep.personalagent.feature.attachments.PlusMenu
import io.github.mirageyep.personalagent.feature.attachments.rememberFilePicker
import io.github.mirageyep.personalagent.feature.attachments.rememberImagePicker
import io.github.mirageyep.personalagent.feature.checkins.quoteCheckIn
import io.github.mirageyep.personalagent.feature.memory.MemoryEditorSheet
import io.github.mirageyep.personalagent.feature.memory.MemoryUi
import io.github.mirageyep.personalagent.feature.memory.RememberedActions
import io.github.mirageyep.personalagent.feature.memory.UsedMemoriesContent
import io.github.mirageyep.personalagent.feature.personas.PersonaPickerContent
import io.github.mirageyep.personalagent.feature.switcher.EffortPicker
import io.github.mirageyep.personalagent.feature.switcher.ModelPicker
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherViewModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import io.github.mirageyep.personalagent.feature.threads.RenameThreadDialog
import io.github.mirageyep.personalagent.feature.tools.termuxStatusText
import io.github.mirageyep.personalagent.feature.voice.ReadingBar
import io.github.mirageyep.personalagent.feature.voice.ReadingUi
import io.github.mirageyep.personalagent.feature.voice.VoiceButton
import io.github.mirageyep.personalagent.feature.voice.VoiceHeader
import io.github.mirageyep.personalagent.feature.voice.VoiceUi
import io.github.mirageyep.personalagent.feature.voice.VoiceViewModel
import io.github.mirageyep.personalagent.feature.voice.rememberVoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Everything the chat screen can ask for. Defaults do nothing, which keeps previews and tests short. */
class ChatActions(
    val onBack: () -> Unit = {},
    val onSend: (String) -> Unit = {},
    val onUnsentTaken: () -> Unit = {},
    val onSummary: (String) -> Unit = {},
    val onStop: () -> Unit = {},
    val onModelClick: () -> Unit = {},
    val onError: (ChatMessageUi, ErrorAction) -> Unit = { _, _ -> },
    val onPickImages: () -> Unit = {},
    val onRemoveImage: (String) -> Unit = {},
    val onPickFiles: () -> Unit = {},
    val onRemoveFile: (Int) -> Unit = {},
    val onSelectModel: (String) -> Unit = {},
    val onEffort: (ReasoningEffort?) -> Unit = {},
    val onManageModels: () -> Unit = {},
    val onVariant: (String) -> Unit = {},
    /** Copy, share and regenerate; the screen itself handles edit, details and delete. */
    val onMessage: (ChatMessageUi, MessageAction) -> Unit = { _, _ -> },
    val onEdit: (messageId: String, text: String) -> Unit = { _, _ -> },
    val onDeleteMessage: (String) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onPin: (Boolean) -> Unit = {},
    val onExport: () -> Unit = {},
    val onDeleteThread: () -> Unit = {},
    val onPersonaClick: () -> Unit = {},
    val onMode: (String) -> Unit = {},
    val onManageModes: () -> Unit = {},
    val onIncognito: (Boolean) -> Unit = {},
    val onRemember: (messageId: String, text: String, type: MemoryType) -> Unit = { _, _, _ -> },
    val remembered: RememberedActions = RememberedActions(),
    val onOpenMemory: () -> Unit = {},
    val onDecide: (callId: String, ApprovalDecision) -> Unit = { _, _ -> },
    val onContinue: (messageId: String) -> Unit = {},
    val onToolBanner: (ToolBlock) -> Unit = {},
    val onToolsEnabled: (Boolean) -> Unit = {},
    val onWorkspaceDir: (String) -> Unit = {},
    val onClearToolGrants: () -> Unit = {},
    val onSetUpTermux: () -> Unit = {},
    val onOpenToolSettings: () -> Unit = {},
    val onCancelReminder: (String) -> Unit = {},
    val onAllowNotifications: () -> Unit = {},
    /** Null while there is no Notes page to open. */
    val onOpenNote: ((String) -> Unit)? = null,
    val onStopReading: () -> Unit = {},
    val onOpenVoices: () -> Unit = {}
)

@Composable
fun ChatRoute(
    conversationId: String,
    onBack: () -> Unit,
    onOpenProviders: () -> Unit,
    onEditProvider: (String) -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenModes: () -> Unit,
    onOpenMemory: () -> Unit,
    focusMessageId: String? = null,
    /** The question of a check-in for the composer, once. */
    checkIn: Int? = null,
    onCheckInConsumed: () -> Unit = {},
    onOpenToolSettings: () -> Unit = {},
    onSetUpTermux: () -> Unit = {},
    onOpenNote: ((String) -> Unit)? = null,
    viewModel: ChatViewModel =
        hiltViewModel<ChatViewModel, ChatViewModel.Factory>(key = "$conversationId:$focusMessageId") {
            it.create(conversationId, focusMessageId)
        },
    switcher: ModelSwitcherViewModel =
        hiltViewModel<ModelSwitcherViewModel, ModelSwitcherViewModel.Factory>(key = "switcher:$conversationId") {
            it.create(conversationId)
        },
    voice: VoiceViewModel = hiltViewModel(key = "voice:$conversationId")
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reading by voice.reading.collectAsStateWithLifecycle()
    val codeWord = stringResource(R.string.read_code)
    LaunchedEffect(state.messages) { if (!state.loading) voice.onShown(state.messages.mapTo(HashSet()) { it.id }) }
    val models by switcher.state.collectAsStateWithLifecycle()
    var switching by rememberSaveable { mutableStateOf(false) }
    var choosingPersona by rememberSaveable { mutableStateOf(false) }
    var retryAfterPermission by rememberSaveable { mutableStateOf<String?>(null) }
    val requestLan =
        rememberLanPermissionRequest { granted ->
            retryAfterPermission?.takeIf { granted }?.let { id ->
                val canContinue = state.messages.any { it.id == id && it.canContinue }
                if (canContinue) viewModel.continueReply(id) else viewModel.retry(id)
            }
            retryAfterPermission = null
        }
    LaunchedEffect(state.missing) { if (state.missing) onBack() }
    SideEffect { voice.onLeft = viewModel::addToDraft }
    // Termux may have been installed or allowed while Cupcake was in the background.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshTools()
        onPauseOrDispose {}
    }
    OnKeyShortcut(KeyShortcut.SwitchModel) { switching = true }
    OnKeyShortcut(KeyShortcut.Stop, enabled = state.generating) { viewModel.stop() }
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val exported = stringResource(R.string.thread_exported)
    val exportFailed = stringResource(R.string.thread_export_failed)
    val export =
        rememberTextExport("text/markdown") { ok ->
            scope.launch { snackbar.showSnackbar(if (ok) exported else exportFailed) }
        }
    val pickImages = rememberImagePicker(viewModel::addImages)
    val pickFiles = rememberFilePicker(viewModel::addFiles)
    val asksAgain = stringResource(R.string.thread_asks_again)
    val reminderCancelled = stringResource(R.string.reminder_cancelled)
    val requestNotifications = rememberNotificationPermissionRequest { viewModel.refreshNotifications() }

    fun copy(text: String) {
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Cupcake", text))) }
    }

    ChatScreen(
        state = state,
        // After a rotation the saved state has the text and counts first.
        draft = rememberTextFieldState(viewModel.begunText),
        onDraft = viewModel::keepDraft,
        snackbar = snackbar,
        focusMessageId = focusMessageId,
        checkIn = checkIn,
        onCheckInConsumed = onCheckInConsumed,
        models = models,
        modelMenuOpen = switching,
        onModelMenu = { switching = it },
        voice = rememberVoice(voice),
        aloud = reading,
        actions =
            ChatActions(
                onBack = onBack,
                onSend = { viewModel.send(it) },
                onUnsentTaken = viewModel::takeUnsent,
                onSummary = { viewModel.correctSummary(it) },
                onStop = { viewModel.stop() },
                onModelClick = { switching = true },
                onError = { message, action ->
                    when (action) {
                        ErrorAction.CONTINUE -> viewModel.continueReply(message.id)

                        ErrorAction.RETRY -> viewModel.retry(message.id)

                        ErrorAction.SWITCH_MODEL -> switching = true

                        ErrorAction.EDIT_PROVIDER -> message.providerId?.let(onEditProvider)

                        ErrorAction.ALLOW_LAN -> {
                            retryAfterPermission = message.id
                            requestLan()
                        }

                        ErrorAction.TOOL_SETTINGS -> onOpenToolSettings()
                    }
                },
                onPickImages = pickImages,
                onRemoveImage = viewModel::removeImage,
                onPickFiles = pickFiles,
                onRemoveFile = viewModel::removeFile,
                onSelectModel = { switcher.select(it, forThread = true) },
                onEffort = { switcher.setEffort(it, forThread = true) },
                onManageModels = onOpenProviders,
                onVariant = { viewModel.showVariant(it) },
                onMessage = { message, action ->
                    when (action) {
                        MessageAction.COPY ->
                            copy(if (message.fromUser) message.text else MarkdownText.strip(message.text))

                        MessageAction.COPY_MARKDOWN -> copy(message.text)

                        MessageAction.SHARE ->
                            context.shareText(if (message.fromUser) message.text else MarkdownText.strip(message.text))

                        MessageAction.REGENERATE -> viewModel.retry(message.id)

                        MessageAction.READ_ALOUD -> voice.read(message.id, message.text, codeWord)

                        MessageAction.STOP_READING -> voice.stopReading()

                        else -> Unit
                    }
                },
                onEdit = { id, text -> viewModel.edit(id, text) },
                onDeleteMessage = { viewModel.deleteMessage(it) },
                onRename = { viewModel.rename(it) },
                onPin = { viewModel.setPinned(it) },
                onExport = { viewModel.export(export) },
                onDeleteThread = viewModel::deleteThread,
                onPersonaClick = { choosingPersona = true },
                onMode = { viewModel.setMode(it) },
                onManageModes = onOpenModes,
                onIncognito = { viewModel.setIncognito(it) },
                onRemember = { id, text, type -> viewModel.remember(id, text, type) },
                remembered =
                    RememberedActions(
                        onUndo = { viewModel.undoMemory(it) },
                        onKeep = { viewModel.keepMemory(it) },
                        onDiscard = { viewModel.discardMemory(it) }
                    ),
                onOpenMemory = onOpenMemory,
                onDecide = { callId, decision -> viewModel.decide(callId, decision) },
                onContinue = { viewModel.continueReply(it) },
                onToolsEnabled = { viewModel.setTools(it) },
                onWorkspaceDir = { viewModel.setWorkspaceDir(it) },
                onClearToolGrants = {
                    viewModel.clearToolGrants()
                    scope.launch { snackbar.showSnackbar(asksAgain) }
                },
                onSetUpTermux = onSetUpTermux,
                onOpenToolSettings = onOpenToolSettings,
                onCancelReminder = {
                    viewModel.cancelReminder(it)
                    scope.launch { snackbar.showSnackbar(reminderCancelled) }
                },
                onAllowNotifications = requestNotifications,
                onOpenNote = onOpenNote,
                onStopReading = voice::stopReading,
                onOpenVoices = context::openVoiceSettings,
                onToolBanner = { block ->
                    when (block) {
                        ToolBlock.MODEL_HAS_NO_TOOLS -> switching = true
                        ToolBlock.ALL_TOOLS_OFF -> onOpenToolSettings()
                        else -> onSetUpTermux()
                    }
                }
            )
    )
    if (choosingPersona) {
        CupcakeSheet(onDismiss = { choosingPersona = false }) { close ->
            PersonaPickerContent(
                personas = state.personas,
                selectedId = state.persona?.id,
                onSelect = {
                    viewModel.setPersona(it)
                    close()
                },
                onManage = {
                    choosingPersona = false
                    onOpenPersonas()
                }
            )
        }
    }
}

/** One conversation: messages as a page of text, with the composer below. */
@Composable
fun ChatScreen(
    state: ChatUiState,
    actions: ChatActions,
    modifier: Modifier = Modifier,
    draft: TextFieldState = rememberTextFieldState(),
    /** The text of a new message, whenever it changes. */
    onDraft: (String) -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    focusMessageId: String? = null,
    checkIn: Int? = null,
    onCheckInConsumed: () -> Unit = {},
    /** Every model there is to choose from, and this thread's choice. */
    models: SwitcherUiState = SwitcherUiState(),
    modelMenuOpen: Boolean = false,
    onModelMenu: (Boolean) -> Unit = {},
    voice: VoiceUi = VoiceUi(),
    /** Reading answers aloud. */
    aloud: ReadingUi = ReadingUi()
) {
    val scope = rememberCoroutineScope()
    var effortOpen by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<ChatMessageUi?>(null) }
    var viewing by remember { mutableStateOf<ImageUi?>(null) }
    var reading by remember { mutableStateOf<TextFile?>(null) }
    var remembering by remember { mutableStateOf<ChatMessageUi?>(null) }
    var usedMemories by remember { mutableStateOf<List<MemoryUi>?>(null) }
    var regenerating by remember { mutableStateOf<ChatMessageUi?>(null) }
    var toolsSheet by rememberSaveable { mutableStateOf(false) }
    var summarySheet by rememberSaveable { mutableStateOf(false) }

    // Turning terminal mode on shows its sheet: whether Termux is ready, and the project folder.
    fun setTools(on: Boolean) {
        actions.onToolsEnabled(on)
        if (on) toolsSheet = true
    }
    val noVision = stringResource(R.string.image_no_vision, state.modelName.orEmpty())
    val switchModel = stringResource(R.string.model_chip_action)

    // What was being written before "Edit" took over the field.
    var parked by rememberSaveable { mutableStateOf("") }

    fun stopEditing() {
        editing = null
        draft.setTextAndPlaceCursorAtEnd(parked)
        parked = ""
    }
    BackHandler(enabled = editing != null) { stopEditing() }
    // At once and not when the page goes: another page of this chat, for a found message, is made before that.
    LaunchedEffect(draft) {
        snapshotFlow { if (editing != null) parked else draft.text.toString() }.collect { onDraft(it) }
    }
    val composerFocus = remember { FocusRequester() }
    LaunchedEffect(editing) { if (editing != null) composerFocus.requestFocus() }
    LaunchedEffect(state.unsent) {
        val text = state.unsent ?: return@LaunchedEffect
        if (editing != null) {
            parked = listOf(text, parked).filter { it.isNotBlank() }.joinToString("\n")
        } else {
            draft.edit {
                replace(0, 0, if (length == 0) text else text + "\n")
                placeCursorAtEnd()
            }
        }
        actions.onUnsentTaken()
    }
    val questions = stringArrayResource(R.array.check_in_questions)
    LaunchedEffect(checkIn) {
        if (checkIn == null) return@LaunchedEffect
        // The field may hold a sent message that is being changed; the question belongs to a new one.
        if (editing != null) stopEditing()
        draft.quoteCheckIn(questions, checkIn)
        composerFocus.requestFocus()
        onCheckInConsumed()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PaTopBar(
                title = state.title.ifBlank { stringResource(R.string.thread_untitled) },
                onBack = actions.onBack,
                actions = {
                    if (state.toolsOn) {
                        IconButton(onClick = { toolsSheet = true }) {
                            Icon(
                                painterResource(R.drawable.ic_terminal),
                                contentDescription = stringResource(R.string.chat_tools_indicator),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (state.incognito) {
                        Icon(
                            painterResource(R.drawable.ic_visibility_off),
                            contentDescription = stringResource(R.string.incognito_on),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.xs).size(20.dp)
                        )
                    }
                    ThreadMenu(
                        state,
                        actions,
                        onTools = { setTools(!state.toolsOn) },
                        onSummary = { summarySheet = true }
                    )
                }
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                state.toolBlock?.let { ToolsBanner(it, actions.onToolBanner) }
                ReadingBar(aloud.state, actions.onStopReading, actions.onOpenVoices)
                val pictures = state.draftImages
                val files = state.draftFiles
                Composer(
                    state = draft,
                    onSend = {
                        val text = draft.text.toString()
                        val edited = editing
                        if (edited != null) {
                            actions.onEdit(edited, text)
                            stopEditing()
                        } else {
                            actions.onSend(text)
                            draft.clearText()
                        }
                    },
                    canSend =
                        state.modelName != null && pictures.loading == 0 && files.loading == 0 &&
                            (state.vision || pictures.images.isEmpty()) && !voice.state.active,
                    generating = state.generating,
                    onStop = actions.onStop,
                    enterToSend = state.enterToSend,
                    placeholder = stringResource(R.string.chat_composer_hint),
                    focusRequester = composerFocus,
                    hasAttachments = editing == null && (pictures.images.isNotEmpty() || files.files.isNotEmpty()),
                    minLines = 1,
                    header = {
                        Column {
                            if (editing != null) {
                                EditingHeader(onCancel = ::stopEditing)
                            } else {
                                AttachmentStrip(
                                    pictures,
                                    actions.onRemoveImage,
                                    warning = noVision.takeIf { !state.vision && pictures.images.isNotEmpty() },
                                    files = files,
                                    onRemoveFile = actions.onRemoveFile
                                )
                            }
                            VoiceHeader(voice, draft)
                        }
                    },
                    controls = {
                        ModelPicker(
                            models = models,
                            selectedRef = models.thread?.ref,
                            modelName = state.modelName,
                            expanded = modelMenuOpen,
                            onExpandedChange = onModelMenu,
                            onSelect = actions.onSelectModel,
                            onManage = actions.onManageModels,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val efforts = models.thread?.efforts.orEmpty()
                        if (efforts.isNotEmpty()) {
                            EffortPicker(
                                efforts = efforts,
                                selected = models.thread?.effort,
                                expanded = effortOpen,
                                onExpandedChange = { effortOpen = it },
                                onSelect = actions.onEffort
                            )
                        }
                    },
                    more =
                        if (editing != null) {
                            null
                        } else {
                            {
                                PlusMenu(
                                    onImage = {
                                        if (state.vision || state.modelName == null) {
                                            actions.onPickImages()
                                        } else {
                                            scope.launch {
                                                val result = snackbar.showSnackbar(
                                                    noVision,
                                                    switchModel,
                                                    duration = SnackbarDuration.Long
                                                )
                                                if (result == SnackbarResult.ActionPerformed) actions.onModelClick()
                                            }
                                        }
                                    },
                                    onFile = actions.onPickFiles,
                                    terminal = state.toolsOn,
                                    onTerminal = ::setTools,
                                    terminalStatus = termuxStatusText(state.termux).takeIf { state.toolsOn },
                                    personaName = state.persona?.name,
                                    onPersona = actions.onPersonaClick,
                                    modes = state.modes,
                                    onMode = actions.onMode,
                                    onManageModes = actions.onManageModes,
                                    onSpeak = voice.onSpeak.takeIf { voice.state.offered }
                                )
                            }
                        },
                    voice = if (voice.state.button) ({ VoiceButton(voice) }) else null,
                    modifier =
                        Modifier
                            .widthIn(max = Spacing.contentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.m)
                            .padding(top = Spacing.xs, bottom = Spacing.xs)
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            MessageList(
                state = state,
                actions = actions,
                reading = aloud,
                focusMessageId = focusMessageId,
                onImage = { viewing = it },
                onFile = { reading = it },
                onSummary = { summarySheet = true },
                onUsedMemories = { usedMemories = it },
                onMessage = { message, action ->
                    when (action) {
                        MessageAction.EDIT -> {
                            if (editing == null) parked = draft.text.toString()
                            editing = message.id
                            draft.setTextAndPlaceCursorAtEnd(message.text)
                        }

                        MessageAction.DETAILS -> details = message

                        MessageAction.REMEMBER -> remembering = message

                        MessageAction.DELETE -> deleting = message.id

                        // Tools may have changed files; a new answer does not undo that.
                        MessageAction.REGENERATE ->
                            if (message.changedThings) regenerating = message else actions.onMessage(message, action)

                        else -> actions.onMessage(message, action)
                    }
                }
            )
            CompletionAnnouncer(state.generating)
        }
    }

    viewing?.let { ImageViewer(it) { viewing = null } }
    reading?.let { FileSheet(it) { reading = null } }
    details?.let { message ->
        CupcakeSheet(onDismiss = { details = null }) { MessageDetailsContent(message) }
    }
    remembering?.let { message ->
        MemoryEditorSheet(
            memory = null,
            initialText = MemoryText.clean(MarkdownText.strip(message.text)),
            onSave = { text, type -> actions.onRemember(message.id, text, type) },
            onDismiss = { remembering = null }
        )
    }
    usedMemories?.let { memories ->
        CupcakeSheet(onDismiss = { usedMemories = null }) {
            UsedMemoriesContent(
                memories,
                onOpenMemory = {
                    usedMemories = null
                    actions.onOpenMemory()
                }
            )
        }
    }
    if (summarySheet) {
        state.summary?.let { summary ->
            CupcakeSheet(onDismiss = { summarySheet = false }) { close ->
                SummaryContent(
                    summary,
                    onSave = {
                        actions.onSummary(it)
                        close()
                    }
                )
            }
        }
    }
    if (toolsSheet) {
        CupcakeSheet(onDismiss = { toolsSheet = false }) { close ->
            ThreadToolsContent(
                state = state,
                onToolsEnabled = actions.onToolsEnabled,
                onWorkspaceDir = actions.onWorkspaceDir,
                onClearGrants = actions.onClearToolGrants,
                onSetUpTermux = {
                    close()
                    actions.onSetUpTermux()
                },
                onOpenToolSettings = {
                    close()
                    actions.onOpenToolSettings()
                }
            )
        }
    }
    regenerating?.let { message ->
        ConfirmDialog(
            title = stringResource(R.string.chat_regenerate_tools_title),
            text = stringResource(R.string.chat_regenerate_tools_body),
            confirmLabel = stringResource(R.string.message_regenerate),
            onConfirm = {
                regenerating = null
                actions.onMessage(message, MessageAction.REGENERATE)
            },
            onDismiss = { regenerating = null }
        )
    }
    deleting?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.message_delete_title),
            text = stringResource(R.string.message_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                deleting = null
                actions.onDeleteMessage(id)
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun EditingHeader(onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.message_editing),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onCancel) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.message_editing_cancel),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ThreadMenu(state: ChatUiState, actions: ChatActions, onTools: () -> Unit, onSummary: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun item(label: Int, icon: Int, destructive: Boolean = false, onClick: () -> Unit) = ActionItem(
        label = stringResource(label),
        onClick = {
            open = false
            onClick()
        },
        icon = icon,
        destructive = destructive
    )
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.thread_options)
            )
        }
        ActionMenu(open, { open = false }) {
            item(R.string.thread_rename, R.drawable.ic_edit) { renaming = true }
            when {
                // It has a place of its own in the drawer.
                state.journal -> Unit

                state.pinned -> item(R.string.thread_unpin, R.drawable.ic_keep_off) { actions.onPin(false) }

                else -> item(R.string.thread_pin, R.drawable.ic_keep) { actions.onPin(true) }
            }
            item(
                if (state.incognito) R.string.incognito_turn_off else R.string.incognito_turn_on,
                R.drawable.ic_visibility_off
            ) { actions.onIncognito(!state.incognito) }
            item(
                if (state.toolsOn) R.string.thread_menu_tools_off else R.string.thread_menu_tools_on,
                R.drawable.ic_terminal,
                onClick = onTools
            )
            if (state.toolGrants.isNotEmpty()) {
                item(R.string.thread_menu_ask_again, R.drawable.ic_lock) { actions.onClearToolGrants() }
            }
            if (state.summary != null) item(R.string.summary_title, R.drawable.ic_description, onClick = onSummary)
            item(R.string.thread_export, R.drawable.ic_download) { actions.onExport() }
            item(R.string.action_delete, R.drawable.ic_delete, destructive = true) { deleting = true }
        }
    }
    if (renaming) RenameThreadDialog(state.title, actions.onRename) { renaming = false }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.thread_delete_title),
            text = stringResource(R.string.thread_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                deleting = false
                actions.onDeleteThread()
            },
            onDismiss = { deleting = false }
        )
    }
}

@Composable
private fun MessageList(
    state: ChatUiState,
    actions: ChatActions,
    reading: ReadingUi,
    focusMessageId: String?,
    onImage: (ImageUi) -> Unit,
    onFile: (TextFile) -> Unit,
    onSummary: () -> Unit,
    onUsedMemories: (List<MemoryUi>) -> Unit,
    onMessage: (ChatMessageUi, MessageAction) -> Unit
) {
    val cards =
        ToolCardState(
            reminders = state.reminders,
            notificationsOn = state.notificationsOn,
            onCancelReminder = actions.onCancelReminder,
            onAllowNotifications = actions.onAllowNotifications,
            onOpenNote = actions.onOpenNote
        )
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Follow the stream until the user scrolls up; resume when they return to the end.
    var follow by rememberSaveable { mutableStateOf(focusMessageId == null) }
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
    // The answer to a task is not what the user in the journal waits for.
    val toTask = state.journal && state.messages.getOrNull(state.messages.size - 2)?.taskId != null
    LaunchedEffect(last?.id) { if (last != null && last.streaming && !toTask) follow = true }
    LaunchedEffect(state.focusGone) { if (state.focusGone) follow = true }
    val focusIndex = if (focusMessageId == null) -1 else state.messages.indexOfFirst { it.id == focusMessageId }
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(focusIndex) {
        if (focusIndex >= 0 && !focused) {
            focused = true
            list.scrollToItem(focusIndex)
        }
    }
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
        if (state.journal && !state.loading && state.messages.isEmpty()) {
            EmptyState(
                icon = R.drawable.ic_menu_book,
                title = stringResource(R.string.journal_empty_title),
                body = stringResource(R.string.journal_empty_body),
                modifier = Modifier.align(Alignment.Center)
            )
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().nestedScroll(detachOnScrollUp),
            contentPadding = PaddingValues(horizontal = Spacing.screenCompact, vertical = Spacing.m),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.l)
        ) {
            items(state.messages, key = { it.id }, contentType = { it.fromUser }) { message ->
                Column(
                    Modifier
                        .widthIn(max = Spacing.contentMaxWidth)
                        .fillMaxWidth()
                        .highlightOnce(message.id == focusMessageId)
                ) {
                    if (message.id == state.summary?.beforeId) {
                        SummaryDivider(onSummary, Modifier.padding(bottom = Spacing.l))
                    }
                    message.day?.let { DayLine(it, Modifier.padding(bottom = Spacing.l)) }
                    if (message.id == state.windowStartId) WindowDivider(Modifier.padding(bottom = Spacing.l))
                    if (message.fromUser) {
                        UserMessage(
                            message = message,
                            textScale = state.textScale,
                            generating = state.generating,
                            canRemember = !state.incognito,
                            onImage = onImage,
                            onFile = onFile,
                            onVariant = actions.onVariant,
                            onAction = { onMessage(message, it) }
                        )
                    } else {
                        AssistantMessage(
                            message = message,
                            showThinking = state.showThinking,
                            showUsage = state.showUsage,
                            textScale = state.textScale,
                            latest = message.id == last?.id,
                            generating = state.generating,
                            canRemember = !state.incognito,
                            remembered = actions.remembered,
                            onUsedMemories = { onUsedMemories(message.usedMemories) },
                            onError = { actions.onError(message, it) },
                            onVariant = actions.onVariant,
                            onAction = { onMessage(message, it) },
                            onDecide = actions.onDecide,
                            onContinue = { actions.onContinue(message.id) },
                            cards = cards,
                            reading = reading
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

/** Tints a search result for a moment, so the eye finds it. */
@Composable
private fun Modifier.highlightOnce(enabled: Boolean): Modifier {
    if (!enabled) return this
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) { alpha.animateTo(0f, tween(durationMillis = 1_500, delayMillis = 800)) }
    val color = MaterialTheme.colorScheme.secondaryContainer
    return drawBehind {
        val inset = Spacing.s.toPx()
        drawRoundRect(
            color = color.copy(alpha = 0.6f * alpha.value),
            topLeft = Offset(-inset, -inset),
            size = Size(size.width + 2 * inset, size.height + 2 * inset),
            cornerRadius = CornerRadius(Spacing.m.toPx())
        )
    }
}
