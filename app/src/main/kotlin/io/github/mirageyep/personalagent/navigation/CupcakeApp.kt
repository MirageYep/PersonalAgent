package io.github.mirageyep.personalagent.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.OnKeyShortcut
import io.github.mirageyep.personalagent.feature.backup.DataRoute
import io.github.mirageyep.personalagent.feature.chat.ChatRoute
import io.github.mirageyep.personalagent.feature.gallery.GalleryScreen
import io.github.mirageyep.personalagent.feature.home.TodayRoute
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.feature.memory.MemoryRoute
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsRoute
import io.github.mirageyep.personalagent.feature.memory.ProfileRoute
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingRoute
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorRoute
import io.github.mirageyep.personalagent.feature.personas.PersonasRoute
import io.github.mirageyep.personalagent.feature.providers.EditorTarget
import io.github.mirageyep.personalagent.feature.providers.ImportRoute
import io.github.mirageyep.personalagent.feature.providers.ModelsRoute
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorRoute
import io.github.mirageyep.personalagent.feature.providers.ProvidersRoute
import io.github.mirageyep.personalagent.feature.settings.AppearanceRoute
import io.github.mirageyep.personalagent.feature.settings.ChatSettingsRoute
import io.github.mirageyep.personalagent.feature.settings.LicensesRoute
import io.github.mirageyep.personalagent.feature.settings.PrivacyScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsRoute
import io.github.mirageyep.personalagent.feature.threads.ThreadsRoute

private data class Tab(
    val key: NavKey,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int
)

private val Tabs =
    listOf(
        Tab(TodayKey, R.string.nav_today, R.drawable.ic_wb_sunny, R.drawable.ic_wb_sunny_filled),
        Tab(ThreadsKey, R.string.nav_threads, R.drawable.ic_forum, R.drawable.ic_forum_filled),
        Tab(MemoryKey, R.string.nav_memory, R.drawable.ic_neurology, R.drawable.ic_neurology_filled)
    )

/** App shell: adaptive navigation bar/rail for the three tabs, Navigation 3 for the screens. */
@Composable
fun CupcakeApp(
    modifier: Modifier = Modifier,
    request: LaunchRequest? = null,
    onRequestConsumed: () -> Unit = {},
    /** Nothing is set up yet, so the first-run steps are shown. */
    onboarding: Boolean = false
) {
    // Only the first value counts: the stack stays as it is when the first-run steps end.
    val backStack =
        rememberNavBackStack(*(if (onboarding) arrayOf<NavKey>(TodayKey, OnboardingKey) else arrayOf<NavKey>(TodayKey)))
    val navigator = remember(backStack) { TopLevelNavigator(backStack) }
    LaunchedEffect(onboarding) {
        // "Delete everything" ends here while the app is open.
        if (onboarding && OnboardingKey !in backStack) {
            navigator.selectTab(TodayKey)
            navigator.navigate(OnboardingKey)
        }
    }
    // For Today, which may have to be brought back first.
    var todayRequest by remember { mutableStateOf<LaunchRequest?>(null) }
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        if (request is LaunchRequest.ImportProviders) {
            navigator.navigate(ImportKey(request.link))
        } else {
            navigator.selectTab(TodayKey)
            todayRequest = request
        }
        onRequestConsumed()
    }
    // Not where leaving would lose unsaved changes.
    val canLeave = backStack.last().let { it is ChatKey || it in TopLevelKeys || it == SettingsKey }
    OnKeyShortcut(KeyShortcut.NewThread, enabled = canLeave) {
        navigator.selectTab(TodayKey)
        todayRequest = LaunchRequest.NewThread
    }
    OnKeyShortcut(KeyShortcut.SwitchModel, enabled = canLeave) {
        navigator.selectTab(TodayKey)
        todayRequest = LaunchRequest.SwitchModel
    }
    val adaptiveType = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2())

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteType = if (navigator.isAtTopLevel) adaptiveType else NavigationSuiteType.None,
        containerColor = MaterialTheme.colorScheme.surface,
        navigationItems = {
            Tabs.forEach { tab ->
                val selected = navigator.currentTab == tab.key
                NavigationSuiteItem(
                    selected = selected,
                    onClick = { navigator.selectTab(tab.key) },
                    icon = {
                        Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null)
                    },
                    label = { Text(stringResource(tab.label)) }
                )
            }
        }
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = { navigator.back() },
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator()
                ),
            entryProvider =
                entryProvider {
                    entry<TodayKey> {
                        TodayRoute(
                            onOpenSettings = { navigator.navigate(SettingsKey) },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onOpenChat = { navigator.navigate(ChatKey(it)) },
                            onOpenPersonas = { navigator.navigate(PersonasKey) },
                            onOpenMemory = { navigator.selectTab(MemoryKey) },
                            request = todayRequest,
                            onRequestConsumed = { todayRequest = null }
                        )
                    }
                    entry<OnboardingKey> {
                        OnboardingRoute(
                            onAddProvider = { navigator.navigate(ProviderEditorKey(presetId = it)) },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onOpenPrivacy = { navigator.navigate(PrivacyKey) },
                            onDone = { navigator.selectTab(TodayKey) }
                        )
                    }
                    entry<ThreadsKey> {
                        ThreadsRoute(onOpenChat = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) })
                    }
                    entry<ChatKey> { key ->
                        ChatRoute(
                            conversationId = key.conversationId,
                            focusMessageId = key.messageId,
                            onBack = { navigator.back() },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onEditProvider = { navigator.navigate(ProviderEditorKey(providerId = it)) },
                            onOpenPersonas = { navigator.navigate(PersonasKey) },
                            onOpenMemory = { navigator.selectTab(MemoryKey) }
                        )
                    }
                    entry<MemoryKey> {
                        MemoryRoute(
                            onOpenProfile = { navigator.navigate(ProfileKey) },
                            onOpenSettings = { navigator.navigate(MemorySettingsKey) },
                            onOpenSource = { id, messageId -> navigator.navigate(ChatKey(id, messageId)) }
                        )
                    }
                    entry<ProfileKey> { ProfileRoute(onBack = { navigator.back() }) }
                    entry<MemorySettingsKey> { MemorySettingsRoute(onBack = { navigator.back() }) }
                    entry<PersonasKey> {
                        PersonasRoute(
                            onBack = { navigator.back() },
                            onEdit = { navigator.navigate(PersonaEditorKey(it)) }
                        )
                    }
                    entry<PersonaEditorKey> { key ->
                        PersonaEditorRoute(personaId = key.personaId, onClose = { navigator.back() })
                    }
                    entry<SettingsKey> {
                        SettingsRoute(
                            onBack = { navigator.back() },
                            onOpenProviders = { navigator.navigate(ProvidersKey) },
                            onOpenPersonas = { navigator.navigate(PersonasKey) },
                            onOpenMemory = { navigator.navigate(MemorySettingsKey) },
                            onOpenAppearance = { navigator.navigate(AppearanceKey) },
                            onOpenChatSettings = { navigator.navigate(ChatSettingsKey) },
                            onOpenData = { navigator.navigate(DataKey) },
                            onOpenPrivacy = { navigator.navigate(PrivacyKey) },
                            onOpenLicenses = { navigator.navigate(LicensesKey) },
                            onOpenGallery = if (BuildConfig.DEBUG) ({ navigator.navigate(GalleryKey) }) else null
                        )
                    }
                    entry<AppearanceKey> { AppearanceRoute(onBack = { navigator.back() }) }
                    entry<ChatSettingsKey> { ChatSettingsRoute(onBack = { navigator.back() }) }
                    entry<DataKey> { DataRoute(onBack = { navigator.back() }) }
                    entry<PrivacyKey> { PrivacyScreen(onBack = { navigator.back() }) }
                    entry<LicensesKey> { LicensesRoute(onBack = { navigator.back() }) }
                    entry<ProvidersKey> {
                        ProvidersRoute(
                            onBack = { navigator.back() },
                            onAddFromPreset = { navigator.navigate(ProviderEditorKey(presetId = it)) },
                            onAddCustom = { navigator.navigate(ProviderEditorKey(customFormat = it)) },
                            onEdit = { navigator.navigate(ProviderEditorKey(providerId = it)) },
                            onModels = { navigator.navigate(ModelsKey(it)) },
                            onImport = { navigator.navigate(ImportKey(it)) }
                        )
                    }
                    entry<ProviderEditorKey> { key ->
                        ProviderEditorRoute(
                            target = EditorTarget(key.providerId, key.presetId, key.customFormat),
                            onClose = { navigator.back() },
                            onSaved = { id, isNew -> if (isNew) navigator.replace(ModelsKey(id)) else navigator.back() }
                        )
                    }
                    entry<ModelsKey> { key -> ModelsRoute(providerId = key.providerId, onBack = { navigator.back() }) }
                    entry<ImportKey> { key ->
                        ImportRoute(
                            payload = key.payload,
                            onClose = { navigator.back() },
                            onImported = { navigator.popToOrReplace(ProvidersKey) }
                        )
                    }
                    entry<GalleryKey> { GalleryScreen(onBack = { navigator.back() }) }
                }
        )
    }
}
