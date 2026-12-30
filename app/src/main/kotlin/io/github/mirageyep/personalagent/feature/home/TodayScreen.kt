package io.github.mirageyep.personalagent.feature.home

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ComposerPanelState
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.rememberComposerPanelState
import io.github.mirageyep.personalagent.core.designsystem.component.tapEndsTyping
import io.github.mirageyep.personalagent.core.designsystem.component.topBarMakesRoom
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.OnKeyShortcut
import io.github.mirageyep.personalagent.core.ui.clockTime
import io.github.mirageyep.personalagent.core.ui.rememberPhotoPermissionRequest
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import io.github.mirageyep.personalagent.domain.today.Moment
import io.github.mirageyep.personalagent.feature.attachments.DraftFiles
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.rememberFilePicker
import io.github.mirageyep.personalagent.feature.attachments.rememberImagePicker
import io.github.mirageyep.personalagent.feature.checkins.quoteCheckIn
import io.github.mirageyep.personalagent.feature.composer.ComposerActions
import io.github.mirageyep.personalagent.feature.composer.ComposerUiState
import io.github.mirageyep.personalagent.feature.composer.MessageComposer
import io.github.mirageyep.personalagent.feature.composer.RecentPhotosUi
import io.github.mirageyep.personalagent.feature.composer.RecentPhotosViewModel
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.personas.PersonaPickerContent
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetActions
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetState
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherViewModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import io.github.mirageyep.personalagent.feature.threads.ChatsButton
import io.github.mirageyep.personalagent.feature.threads.NewChatButton
import java.time.LocalTime

enum class Greeting { Morning, Afternoon, Evening, Night }

/** Picks the greeting for an hour of the day (0–23). */
fun greetingFor(hour: Int): Greeting = when (hour) {
    in 5..11 -> Greeting.Morning
    in 12..16 -> Greeting.Afternoon
    in 17..21 -> Greeting.Evening
    else -> Greeting.Night
}

data class TodayUiState(
    val greeting: Greeting,
    val userName: String? = null,
    val modelName: String? = null,
    val modelRef: String? = null,
    /** Every model there is to choose from. */
    val models: SwitcherUiState = SwitcherUiState(),
    val efforts: List<ReasoningEffort> = emptyList(),
    val effort: ReasoningEffort? = null,
    val defaultEffort: ReasoningEffort? = null,
    /** Shows the hint to add a provider; off until the database has been read. */
    val needsProvider: Boolean = modelName == null,
    val enterToSend: Boolean = false,
    val vision: Boolean = false,
    val draftImages: DraftImages = DraftImages(),
    val draftFiles: DraftFiles = DraftFiles(),
    val photos: RecentPhotosUi = RecentPhotosUi(),
    /** Null while loading. */
    val personaName: String? = null,
    val personaGreeting: String? = null,
    val incognito: Boolean = false,
    val terminal: Boolean = false,
    val modes: List<ModeUi> = emptyList(),
    /** There is a journal, with a button of its own. */
    val journal: Boolean = false,
    /** The card "My day"; null while it is off, closed or empty. */
    val day: DayList? = null,
    /** Its sentences; null while they are off. */
    val brief: BriefUi? = null,
    /** "On this day". */
    val moments: List<Moment> = emptyList()
)

/** Everything Today can ask for. Defaults do nothing, which keeps previews and tests short. */
class TodayActions(
    val onOpenSessions: () -> Unit = {},
    val onOpenJournal: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenMemory: () -> Unit = {},
    val onNewChat: () -> Unit = {},
    val onAddProvider: () -> Unit = {},
    val onSelectModel: (String) -> Unit = {},
    val onEffort: (ReasoningEffort?) -> Unit = {},
    val onSend: (String) -> Unit = {},
    val onPickImages: () -> Unit = {},
    val onRemoveImage: (String) -> Unit = {},
    val onPickFiles: () -> Unit = {},
    val onRemoveFile: (Int) -> Unit = {},
    val onShowPhotos: () -> Unit = {},
    val onAllowPhotos: () -> Unit = {},
    val onPhoto: (String) -> Unit = {},
    val onTerminal: (Boolean) -> Unit = {},
    val onPersonaClick: () -> Unit = {},
    val onIncognito: (Boolean) -> Unit = {},
    val onMode: (String) -> Unit = {},
    val onManageModes: () -> Unit = {},
    val onCloseDay: () -> Unit = {},
    val onRewriteDay: () -> Unit = {},
    val onOpenMoment: (Moment) -> Unit = {},
    val onHideMoment: (Moment) -> Unit = {},
    val onOpenTasks: () -> Unit = {},
    val onOpenResult: (DayLine.Result) -> Unit = {}
)

@Composable
fun TodayRoute(
    onOpenProviders: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenModes: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenNotes: () -> Unit = {},
    onOpenNote: (String) -> Unit = {},
    onOpenTasks: () -> Unit = {},
    onOpenRun: (id: String, messageId: String?) -> Unit = { id, _ -> onOpenChat(id) },
    request: LaunchRequest? = null,
    onRequestConsumed: () -> Unit = {},
    viewModel: TodayViewModel = hiltViewModel(),
    days: DayViewModel = hiltViewModel(),
    switcher: ModelSwitcherViewModel =
        hiltViewModel<ModelSwitcherViewModel, ModelSwitcherViewModel.Factory>(key = "switcher:today") {
            it.create(null)
        },
    recentPhotos: RecentPhotosViewModel = hiltViewModel()
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val models by switcher.state.collectAsStateWithLifecycle()
    val day by days.day.collectAsStateWithLifecycle()
    val brief by days.brief.collectAsStateWithLifecycle()
    val moments by days.moments.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    LifecycleResumeEffect(days) {
        // Again each time, because Android's choice of 12 or 24 hours can change.
        days.setTimes { clockTime(context, it) }
        onPauseOrDispose {}
    }
    val images by viewModel.draftImages.collectAsStateWithLifecycle()
    val files by viewModel.draftFiles.collectAsStateWithLifecycle()
    val pickImages = rememberImagePicker(viewModel::addImages)
    val pickFiles = rememberFilePicker(viewModel::addFiles)
    val photos by recentPhotos.state.collectAsStateWithLifecycle()
    val allowPhotos = rememberPhotoPermissionRequest(recentPhotos::refresh)
    val currentOpenChat by rememberUpdatedState(onOpenChat)
    LaunchedEffect(viewModel) { viewModel.startedFlow.collect { currentOpenChat(it) } }
    var switching by rememberSaveable { mutableStateOf(false) }
    var choosingPersona by rememberSaveable { mutableStateOf(false) }
    val text = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val questions = stringArrayResource(R.array.check_in_questions)
    val journalTitle = stringResource(R.string.journal_title)
    LaunchedEffect(request) {
        when (request) {
            // Handled by the app shell.
            null, is LaunchRequest.ImportProviders, is LaunchRequest.OpenChat, LaunchRequest.OpenTasks,
            LaunchRequest.OpenHome, LaunchRequest.OpenSettings ->
                return@LaunchedEffect

            LaunchRequest.NewThread -> focus.requestFocus()

            LaunchRequest.SwitchModel -> switching = true

            is LaunchRequest.Share -> {
                if (request.images.isNotEmpty()) viewModel.addImages(request.images)
                // What was already typed stays.
                if (request.text.isNotEmpty()) {
                    text.edit { append(if (length == 0) request.text else "\n" + request.text) }
                }
                focus.requestFocus()
            }

            is LaunchRequest.CheckIn -> {
                // The answer is an ordinary chat.
                val unused = text.quoteCheckIn(questions, request.question)
                if (unused && images.isEmpty && files.isEmpty) viewModel.reset()
                focus.requestFocus()
            }
        }
        onRequestConsumed()
    }
    OnKeyShortcut(KeyShortcut.SwitchModel) { switching = true }
    val base = remember { TodayUiState(greeting = greetingFor(LocalTime.now().hour)) }
    TodayScreen(
        state =
            base.copy(
                userName = data.userName,
                modelName = data.modelName,
                modelRef = data.modelRef,
                models = models,
                efforts = data.efforts,
                effort = data.effort,
                defaultEffort = data.defaultEffort,
                needsProvider = !data.loading && !data.hasModels,
                enterToSend = data.enterToSend,
                vision = data.vision,
                draftImages = images,
                draftFiles = files,
                photos = photos,
                personaName = data.persona?.name,
                personaGreeting = data.persona?.greeting,
                incognito = data.incognito,
                terminal = data.terminal,
                modes = data.modes,
                journal = data.journal,
                day = day.takeIf { data.hasModels },
                brief = brief,
                moments = if (data.hasModels) moments else emptyList()
            ),
        actions =
            TodayActions(
                onOpenSessions = {
                    focusManager.clearFocus()
                    onOpenSessions()
                },
                onOpenMemory = onOpenMemory,
                onOpenJournal = { viewModel.openJournal(journalTitle) },
                onOpenNotes = onOpenNotes,
                onNewChat = {
                    text.clearText()
                    viewModel.reset()
                    focus.requestFocus()
                },
                onAddProvider = onOpenProviders,
                onSelectModel = viewModel::setModel,
                onEffort = viewModel::setEffort,
                onSend = viewModel::start,
                onPickImages = pickImages,
                onRemoveImage = viewModel::removeImage,
                onPickFiles = pickFiles,
                onRemoveFile = viewModel::removeFile,
                onShowPhotos = recentPhotos::refresh,
                onAllowPhotos = allowPhotos,
                onPhoto = viewModel::togglePhoto,
                onTerminal = viewModel::setTerminal,
                onPersonaClick = { choosingPersona = true },
                onIncognito = viewModel::setIncognito,
                onMode = viewModel::setMode,
                onManageModes = onOpenModes,
                onCloseDay = { days.close() },
                onOpenMoment = { m ->
                    m.noteId?.let(onOpenNote)
                    m.chatId?.let { onOpenRun(it, m.messageId) }
                },
                onHideMoment = { days.hide(it.day) },
                onRewriteDay = days::rewrite,
                onOpenTasks = onOpenTasks,
                onOpenResult = { days.open(it, onOpenRun, onOpenTasks) }
            ),
        modelSheet = switching,
        onModelSheet = { switching = it },
        draft = text,
        focusRequester = focus
    )
    if (choosingPersona) {
        CupcakeSheet(onDismiss = { choosingPersona = false }) { close ->
            PersonaPickerContent(
                personas = data.personas,
                selectedId = data.persona?.id,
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

/**
 * Home: a short greeting in the middle, and the composer at the bottom. The chats are behind the menu button; at the top
 * end are the journal, Notes, Memory and New chat. The tasks are a swipe away (see `HomeHost`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(
    state: TodayUiState,
    modifier: Modifier = Modifier,
    actions: TodayActions = TodayActions(),
    modelSheet: Boolean = false,
    onModelSheet: (Boolean) -> Unit = {},
    draft: TextFieldState = rememberTextFieldState(),
    focusRequester: FocusRequester = remember { FocusRequester() },
    panel: ComposerPanelState = rememberComposerPanelState()
) {
    Scaffold(
        modifier = modifier,
        topBar = { if (!topBarMakesRoom(panel)) HomeTopBar(state.journal, actions) },
        // The composer keeps clear of what is below it by itself.
        contentWindowInsets =
            WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val scroll = rememberScrollState()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .tapEndsTyping(panel)
                    .verticalScroll(scroll),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Welcome(
                        state,
                        Modifier.goesWithoutRoom(scroll).padding(horizontal = Spacing.xl, vertical = Spacing.l)
                    )
                    if (state.needsProvider) {
                        EmptyState(
                            icon = R.drawable.ic_key,
                            title = stringResource(R.string.today_empty_title),
                            body = stringResource(R.string.today_empty_body),
                            modifier = Modifier.padding(horizontal = Spacing.l),
                            action = {
                                Button(onClick = actions.onAddProvider) {
                                    Text(stringResource(R.string.providers_add))
                                }
                            }
                        )
                    }
                    // While the keyboard or the panel is open the greeting and what is typed have the room.
                    val room = !WindowInsets.isImeVisible && !panel.isOpen
                    if ((state.day != null || state.moments.isNotEmpty()) && room) {
                        DayCard(
                            state.day,
                            state.brief,
                            state.moments,
                            actions,
                            Modifier
                                .widthIn(max = Spacing.contentMaxWidth)
                                .padding(horizontal = Spacing.l)
                                .padding(bottom = Spacing.l)
                        )
                    }
                }
            }
            val focus = LocalFocusManager.current
            MessageComposer(
                draft = draft,
                state = state.composer(),
                actions =
                    actions.composer(
                        onSend = {
                            actions.onSend(it)
                            draft.clearText()
                            focus.clearFocus() // closes the keyboard, so the reply has the whole screen
                            panel.close()
                        }
                    ),
                placeholder = stringResource(R.string.composer_hint),
                focusRequester = focusRequester,
                panel = panel,
                modelSheet = modelSheet,
                onModelSheet = onModelSheet
            )
        }
    }
}

private fun TodayUiState.composer() = ComposerUiState(
    modelName = modelName,
    target = ModelSheetState(models, modelRef, efforts, effort, defaultEffort, modes),
    vision = vision,
    enterToSend = enterToSend,
    images = draftImages,
    files = draftFiles,
    photos = photos,
    terminal = terminal,
    incognito = incognito,
    personaName = personaName
)

private fun TodayActions.composer(onSend: (String) -> Unit) = ComposerActions(
    onSend = onSend,
    target = ModelSheetActions(onSelectModel, onEffort, onMode, onAddProvider, onManageModes),
    onPickImages = onPickImages,
    onRemoveImage = onRemoveImage,
    onPickFiles = onPickFiles,
    onRemoveFile = onRemoveFile,
    onShowPhotos = onShowPhotos,
    onAllowPhotos = onAllowPhotos,
    onPhoto = onPhoto,
    onTerminal = onTerminal,
    onPersona = onPersonaClick,
    onIncognito = onIncognito,
    onOpenNotes = onOpenNotes,
    onOpenMemory = onOpenMemory
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(journal: Boolean, actions: TodayActions) {
    TopAppBar(
        title = {},
        navigationIcon = { ChatsButton(actions.onOpenSessions) },
        actions = {
            if (journal) {
                IconButton(onClick = actions.onOpenJournal) {
                    Icon(
                        painterResource(R.drawable.ic_menu_book),
                        contentDescription = stringResource(R.string.journal_title)
                    )
                }
            }
            IconButton(onClick = actions.onOpenNotes) {
                Icon(
                    painterResource(R.drawable.ic_sticky_note_2),
                    contentDescription = stringResource(R.string.nav_notes)
                )
            }
            IconButton(onClick = actions.onOpenMemory) {
                Icon(painterResource(R.drawable.ic_neurology), contentDescription = stringResource(R.string.nav_memory))
            }
            NewChatButton(actions.onNewChat)
        },
        expandedHeight = Spacing.topBarHeight,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
    )
}

/** Fades the greeting away before a high composer, as on a phone on its side, would cut through its first line. */
@Composable
private fun Modifier.goesWithoutRoom(scroll: ScrollState): Modifier {
    val line = MaterialTheme.typography.displaySmall.lineHeight
    return graphicsLayer { alpha = ((scroll.viewportSize - line.toPx()) / Spacing.l.toPx() - 1f).coerceIn(0f, 1f) }
}

/** Only a short greeting, with the user's name when "About you" has one; a persona's own greeting takes its place. */
@Composable
private fun Welcome(state: TodayUiState, modifier: Modifier = Modifier) {
    Text(
        text =
            when {
                state.personaGreeting != null -> state.personaGreeting
                state.userName == null -> stringResource(state.greeting.textRes())
                else -> stringResource(state.greeting.namedTextRes(), state.userName)
            },
        style = MaterialTheme.typography.displaySmall,
        textAlign = TextAlign.Center,
        modifier = modifier.semantics { heading() }
    )
}

private fun Greeting.textRes(): Int = when (this) {
    Greeting.Morning -> R.string.greeting_morning
    Greeting.Afternoon -> R.string.greeting_afternoon
    Greeting.Evening -> R.string.greeting_evening
    Greeting.Night -> R.string.greeting_night
}

private fun Greeting.namedTextRes(): Int = when (this) {
    Greeting.Morning -> R.string.greeting_morning_name
    Greeting.Afternoon -> R.string.greeting_afternoon_name
    Greeting.Evening -> R.string.greeting_evening_name
    Greeting.Night -> R.string.greeting_night_name
}
