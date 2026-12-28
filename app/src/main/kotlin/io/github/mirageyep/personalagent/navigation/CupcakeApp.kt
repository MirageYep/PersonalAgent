package io.github.mirageyep.personalagent.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.slideBack
import io.github.mirageyep.personalagent.core.designsystem.theme.slideOver
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.OnKeyShortcut
import io.github.mirageyep.personalagent.feature.backup.DataRoute
import io.github.mirageyep.personalagent.feature.chat.ChatRoute
import io.github.mirageyep.personalagent.feature.checkins.CheckInsRoute
import io.github.mirageyep.personalagent.feature.gallery.GalleryScreen
import io.github.mirageyep.personalagent.feature.home.TodayRoute
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.feature.lock.AppLockRoute
import io.github.mirageyep.personalagent.feature.lock.LockRoute
import io.github.mirageyep.personalagent.feature.memory.LifeMapRoute
import io.github.mirageyep.personalagent.feature.memory.MeaningRoute
import io.github.mirageyep.personalagent.feature.memory.MemoryRoute
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsRoute
import io.github.mirageyep.personalagent.feature.memory.ProfileRoute
import io.github.mirageyep.personalagent.feature.modes.ModeEditorRoute
import io.github.mirageyep.personalagent.feature.modes.ModesRoute
import io.github.mirageyep.personalagent.feature.notes.NotesRoute
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingRoute
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorRoute
import io.github.mirageyep.personalagent.feature.personas.PersonasRoute
import io.github.mirageyep.personalagent.feature.providers.EditorTarget
import io.github.mirageyep.personalagent.feature.providers.ImportRoute
import io.github.mirageyep.personalagent.feature.providers.ModelEditorRoute
import io.github.mirageyep.personalagent.feature.providers.ModelsRoute
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorRoute
import io.github.mirageyep.personalagent.feature.providers.ProvidersRoute
import io.github.mirageyep.personalagent.feature.providers.ScanRoute
import io.github.mirageyep.personalagent.feature.settings.AppearanceRoute
import io.github.mirageyep.personalagent.feature.settings.ChatSettingsRoute
import io.github.mirageyep.personalagent.feature.settings.LicensesRoute
import io.github.mirageyep.personalagent.feature.settings.PrivacyScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsRoute
import io.github.mirageyep.personalagent.feature.tasks.TaskEditorRoute
import io.github.mirageyep.personalagent.feature.tasks.TasksRoute
import io.github.mirageyep.personalagent.feature.threads.ThreadsRoute
import io.github.mirageyep.personalagent.feature.today.TodaySettingsRoute
import io.github.mirageyep.personalagent.feature.tools.TermuxSetupRoute
import io.github.mirageyep.personalagent.feature.tools.ToolsSettingsRoute
import io.github.mirageyep.personalagent.feature.usage.PricesRoute
import io.github.mirageyep.personalagent.feature.usage.UsageRoute
import kotlinx.coroutines.launch

/**
 * App shell: Home at the bottom of the stack, with the chats in a drawer on one side and the terminal tasks on a page on
 * the other, and Navigation 3 for the screens pushed over it.
 */
@Composable
fun CupcakeApp(
    modifier: Modifier = Modifier,
    request: LaunchRequest? = null,
    onRequestConsumed: () -> Unit = {},
    /** Nothing is set up yet, so the first-run steps are shown. */
    onboarding: Boolean = false,
    /** The app lock is closed: no page is composed, and what another app asked for waits. */
    locked: Boolean = false,
    viewModel: AppViewModel = hiltViewModel()
) {
    // Only the first value counts: the stack stays as it is when the first-run steps end.
    val backStack =
        rememberNavBackStack(*(if (onboarding) arrayOf<NavKey>(TodayKey, OnboardingKey) else arrayOf<NavKey>(TodayKey)))
    val navigator = remember(backStack) { TopLevelNavigator(backStack) }
    LaunchedEffect(onboarding) {
        // "Delete everything" ends here while the app is open.
        if (onboarding && OnboardingKey !in backStack) {
            navigator.home()
            navigator.navigate(OnboardingKey)
        }
    }
    // The chats slide in over Home from one side, the terminal tasks from the other.
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val tasks = rememberSidePageState()
    val scope = rememberCoroutineScope()

    /** Home itself, with nothing over it. */
    fun showHome() {
        navigator.home()
        scope.launch { drawer.close() }
        scope.launch { tasks.close() }
    }

    // For Today, which may have to be brought back first.
    var todayRequest by remember { mutableStateOf<LaunchRequest?>(null) }
    // For the journal: its chat and the question. Not in its key, which would bring the question back later.
    var journalRequest by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val journalTitle = stringResource(R.string.journal_title)
    LaunchedEffect(request, locked) {
        if (request == null || locked) return@LaunchedEffect
        when (request) {
            is LaunchRequest.ImportProviders -> navigator.navigate(viewModel.receive(request.link))

            is LaunchRequest.OpenChat -> {
                showHome()
                navigator.navigate(ChatKey(request.conversationId, request.messageId))
            }

            LaunchRequest.OpenHome -> showHome()

            LaunchRequest.OpenSettings -> {
                showHome()
                navigator.navigate(SettingsKey)
            }

            is LaunchRequest.CheckIn -> {
                val journal = viewModel.journal(journalTitle)
                if (journal == null) {
                    showHome()
                    todayRequest = request
                } else {
                    navigator.showChat(journal)
                    scope.launch { drawer.close() }
                    scope.launch { tasks.close() }
                    journalRequest = journal to request.question
                }
            }

            LaunchRequest.OpenTasks -> {
                navigator.home()
                drawer.close()
                tasks.open()
            }

            else -> {
                showHome()
                todayRequest = request
            }
        }
        onRequestConsumed()
    }
    // Not where leaving would lose unsaved changes.
    val canLeave =
        backStack.last().let {
            it is ChatKey || it == TodayKey || it == MemoryKey || it == SettingsKey || it is NotesKey
        }
    OnKeyShortcut(KeyShortcut.NewThread, enabled = canLeave && !locked) {
        showHome()
        todayRequest = LaunchRequest.NewThread
    }
    OnKeyShortcut(KeyShortcut.SwitchModel, enabled = canLeave && !locked) {
        showHome()
        todayRequest = LaunchRequest.SwitchModel
    }
    // Above everything that can take the screens away: the decorators drop the state and the view models of all pages when
    // they leave the composition.
    val entries =
        rememberDecoratedNavEntries(
            backStack = navigator.screens,
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator()
                ),
            entryProvider =
                entryProvider {
                    entry<HomeKey> {
                        HomeHost(
                            drawerState = drawer,
                            tasksState = tasks,
                            drawer = {
                                ThreadsRoute(
                                    handlesBack = drawer.isOpen,
                                    onOpenChat = { id, messageId ->
                                        navigator.navigate(ChatKey(id, messageId))
                                        scope.launch { drawer.close() }
                                    },
                                    onOpenNote = {
                                        navigator.navigate(NotesKey(it))
                                        scope.launch { drawer.close() }
                                    },
                                    onOpenSettings = {
                                        navigator.navigate(SettingsKey)
                                        scope.launch { drawer.close() }
                                    }
                                )
                            },
                            tasks = {
                                TasksRoute(
                                    onOpenChat = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) },
                                    onEditTask = { navigator.navigate(TaskEditorKey(it)) },
                                    onBack = { scope.launch { tasks.close() } }
                                )
                            }
                        ) {
                            TodayRoute(
                                onOpenProviders = { navigator.navigate(ProvidersKey) },
                                onOpenChat = { navigator.navigate(ChatKey(it)) },
                                onOpenPersonas = { navigator.navigate(PersonasKey) },
                                onOpenModes = { navigator.navigate(ModesKey) },
                                onOpenSessions = { scope.launch { drawer.open() } },
                                onOpenMemory = { navigator.navigate(MemoryKey) },
                                onOpenNotes = { navigator.navigate(NotesKey()) },
                                onOpenNote = { navigator.navigate(NotesKey(it)) },
                                onOpenTasks = { scope.launch { tasks.open() } },
                                onOpenRun = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) },
                                request = todayRequest,
                                onRequestConsumed = { todayRequest = null }
                            )
                        }
                    }
                    entry<NotesKey> { key ->
                        NotesRoute(
                            onBack = { navigator.back() },
                            onOpenChat = { navigator.navigate(ChatKey(it)) },
                            noteId = key.noteId
                        )
                    }
                    entry<MemoryKey> {
                        MemoryRoute(
                            onBack = { navigator.back() },
                            onOpenSource = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) },
                            onOpenLifeMap = { navigator.navigate(LifeMapKey) }
                        )
                    }
                    entry<LifeMapKey> {
                        LifeMapRoute(
                            onBack = { navigator.back() },
                            onOpenSource = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) }
                        )
                    }
                    entry<OnboardingKey> {
                        OnboardingRoute(
                            onAddProvider = { navigator.navigate(ProviderEditorKey(presetId = it)) },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onOpenPrivacy = { navigator.navigate(PrivacyKey) },
                            onDone = { navigator.home() }
                        )
                    }
                    entry<ChatKey> { key ->
                        ChatRoute(
                            conversationId = key.conversationId,
                            focusMessageId = key.messageId,
                            checkIn = journalRequest?.takeIf { it.first == key.conversationId }?.second,
                            onCheckInConsumed = { journalRequest = null },
                            onBack = { navigator.back() },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onEditProvider = { navigator.navigate(ProviderEditorKey(providerId = it)) },
                            onOpenPersonas = { navigator.navigate(PersonasKey) },
                            onOpenModes = { navigator.navigate(ModesKey) },
                            onOpenMemory = { navigator.navigate(MemoryKey) },
                            onOpenToolSettings = { navigator.navigate(ToolsSettingsKey) },
                            onSetUpTermux = { navigator.navigate(TermuxSetupKey) },
                            onOpenNote = { navigator.navigate(NotesKey(it)) }
                        )
                    }
                    entry<ToolsSettingsKey> {
                        ToolsSettingsRoute(onBack = {
                            navigator.back()
                        }, onOpenSetup = { navigator.navigate(TermuxSetupKey) })
                    }
                    entry<TermuxSetupKey> { TermuxSetupRoute(onBack = { navigator.back() }) }
                    entry<ProfileKey> { ProfileRoute(onBack = { navigator.back() }) }
                    entry<MemorySettingsKey> {
                        MemorySettingsRoute(
                            onBack = { navigator.back() },
                            onOpenMeaning = { navigator.navigate(MeaningKey) }
                        )
                    }
                    entry<MeaningKey> { MeaningRoute(onBack = { navigator.back() }) }
                    entry<PersonasKey> {
                        PersonasRoute(
                            onBack = { navigator.back() },
                            onEdit = { navigator.navigate(PersonaEditorKey(it)) }
                        )
                    }
                    entry<PersonaEditorKey> { key ->
                        PersonaEditorRoute(personaId = key.personaId, onClose = { navigator.back() })
                    }
                    entry<ModesKey> {
                        ModesRoute(
                            onBack = { navigator.back() },
                            onEdit = { navigator.navigate(ModeEditorKey(it)) }
                        )
                    }
                    entry<ModeEditorKey> { key ->
                        ModeEditorRoute(modeId = key.modeId, onClose = { navigator.back() })
                    }
                    entry<TaskEditorKey> { key ->
                        TaskEditorRoute(taskId = key.taskId, onClose = { navigator.back() })
                    }
                    entry<SettingsKey> {
                        SettingsRoute(
                            onBack = { navigator.back() },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onOpenModes = { navigator.navigate(ModesKey) },
                            onOpenUsage = { navigator.navigate(UsageKey) },
                            onOpenPersonas = { navigator.navigate(PersonasKey) },
                            onOpenMemory = { navigator.navigate(MemorySettingsKey) },
                            onOpenProfile = { navigator.navigate(ProfileKey) },
                            onOpenCheckIns = { navigator.navigate(CheckInsKey) },
                            onOpenToday = { navigator.navigate(TodaySettingsKey) },
                            onOpenAppearance = { navigator.navigate(AppearanceKey) },
                            onOpenChatSettings = { navigator.navigate(ChatSettingsKey) },
                            onOpenTools = { navigator.navigate(ToolsSettingsKey) },
                            onOpenLock = { navigator.navigate(AppLockKey) },
                            onOpenData = { navigator.navigate(DataKey) },
                            onOpenPrivacy = { navigator.navigate(PrivacyKey) },
                            onOpenLicenses = { navigator.navigate(LicensesKey) },
                            onOpenGallery = if (BuildConfig.DEBUG) ({ navigator.navigate(GalleryKey) }) else null
                        )
                    }
                    entry<UsageKey> {
                        UsageRoute(
                            onBack = { navigator.back() },
                            onOpenPrices = { navigator.navigate(PricesKey) }
                        )
                    }
                    entry<PricesKey> { PricesRoute(onBack = { navigator.back() }) }
                    entry<AppearanceKey> { AppearanceRoute(onBack = { navigator.back() }) }
                    entry<ChatSettingsKey> { ChatSettingsRoute(onBack = { navigator.back() }) }
                    entry<AppLockKey> { AppLockRoute(onBack = { navigator.back() }) }
                    entry<DataKey> { DataRoute(onBack = { navigator.back() }) }
                    entry<CheckInsKey> {
                        CheckInsRoute(
                            onBack = { navigator.back() },
                            onEditTask = { navigator.navigate(TaskEditorKey(it)) }
                        )
                    }
                    entry<TodaySettingsKey> { TodaySettingsRoute(onBack = { navigator.back() }) }
                    entry<PrivacyKey> { PrivacyScreen(onBack = { navigator.back() }) }
                    entry<LicensesKey> { LicensesRoute(onBack = { navigator.back() }) }
                    entry<ProvidersKey> {
                        ProvidersRoute(
                            onBack = { navigator.back() },
                            onAddFromPreset = { navigator.navigate(ProviderEditorKey(presetId = it)) },
                            onAddCustom = { navigator.navigate(ProviderEditorKey(customFormat = it)) },
                            onEdit = { navigator.navigate(ProviderEditorKey(providerId = it)) },
                            onModels = { navigator.navigate(ModelsKey(it)) },
                            onScan = { navigator.navigate(ScanKey) },
                            onImport = { navigator.navigate(viewModel.receive(it)) }
                        )
                    }
                    entry<ProviderEditorKey> { key ->
                        ProviderEditorRoute(
                            target = EditorTarget(key.providerId, key.presetId, key.customFormat),
                            onClose = { navigator.back() },
                            onSaved = { id, isNew -> if (isNew) navigator.replace(ModelsKey(id)) else navigator.back() }
                        )
                    }
                    entry<ModelsKey> { key ->
                        ModelsRoute(
                            providerId = key.providerId,
                            onBack = { navigator.back() },
                            onEditModel = { navigator.navigate(ModelEditorKey(it)) }
                        )
                    }
                    entry<ModelEditorKey> { key ->
                        ModelEditorRoute(modelRef = key.modelRef, onClose = { navigator.back() })
                    }
                    entry<ScanKey> {
                        ScanRoute(
                            onClose = { navigator.back() },
                            // Back from the import page does not lead to the camera. A code that comes into view while
                            // the page is already closing is ignored.
                            onFound = {
                                if (navigator.screens.last() == ScanKey) navigator.replace(viewModel.receive(it))
                            }
                        )
                    }
                    entry<ImportKey> { key ->
                        ImportRoute(
                            id = key.id,
                            onClose = { navigator.back() },
                            onImported = { fetchModelsOf ->
                                if (fetchModelsOf != null) {
                                    navigator.replace(ModelsKey(fetchModelsOf))
                                } else {
                                    navigator.popToOrReplace(ProvidersKey)
                                }
                            }
                        )
                    }
                    entry<GalleryKey> { GalleryScreen(onBack = { navigator.back() }) }
                }
        )
    // Behind the screens while they move.
    Surface(modifier.fillMaxSize()) {
        if (locked) {
            LockRoute()
        } else {
            NavDisplay(
                entries = entries,
                onBack = { navigator.back() },
                transitionSpec = { slideOver() },
                popTransitionSpec = { slideBack() },
                predictivePopTransitionSpec = { slideBack() }
            )
        }
    }
}
