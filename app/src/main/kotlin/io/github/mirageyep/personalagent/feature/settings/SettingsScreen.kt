package io.github.mirageyep.personalagent.feature.settings

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Chevron
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.feature.personas.toChoice

data class SettingsUiState(
    /** Display name of the per-app language, or null when following the system. */
    val appLanguage: String?,
    /** Per-app language settings exist from Android 13. */
    val canChangeLanguage: Boolean,
    val versionName: String,
    val helper: HelperModelState = HelperModelState(),
    val secureScreen: Boolean = false,
    val appLock: Boolean = false
)

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenModes: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenCheckIns: () -> Unit,
    onOpenToday: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenData: () -> Unit,
    onOpenTools: () -> Unit = {},
    onOpenPrivacy: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenGallery: (() -> Unit)?,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val helper by viewModel.helper.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val state =
        remember(context) {
            SettingsUiState(
                appLanguage = context.currentAppLanguage(),
                canChangeLanguage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                versionName = BuildConfig.VERSION_NAME
            )
        }
    SettingsScreen(
        state =
            state.copy(
                helper = helper,
                secureScreen = settings?.secureScreen == true,
                appLock = settings?.appLock == true
            ),
        onBack = onBack,
        onProvidersClick = onOpenProviders,
        onHelperModel = { viewModel.setHelper(it) },
        onDefaultModel = { viewModel.setDefaultModel(it) },
        onModesClick = onOpenModes,
        onUsageClick = onOpenUsage,
        onPersonasClick = onOpenPersonas,
        onMemoryClick = onOpenMemory,
        onProfileClick = onOpenProfile,
        onCheckInsClick = onOpenCheckIns,
        onTodayClick = onOpenToday,
        onLanguageClick = { context.openAppLanguageSettings() },
        onAppearanceClick = onOpenAppearance,
        onChatClick = onOpenChatSettings,
        onToolsClick = onOpenTools,
        onSecureScreen = { on -> viewModel.edit { it.copy(secureScreen = on) } },
        onLockClick = onOpenLock,
        onDataClick = onOpenData,
        onPrivacyClick = onOpenPrivacy,
        onLicensesClick = onOpenLicenses,
        onOpenGallery = onOpenGallery
    )
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onProvidersClick: () -> Unit,
    onLanguageClick: () -> Unit,
    onOpenGallery: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onHelperModel: (String?) -> Unit = {},
    onDefaultModel: (String) -> Unit = {},
    onModesClick: () -> Unit = {},
    onUsageClick: () -> Unit = {},
    onPersonasClick: () -> Unit = {},
    onMemoryClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    onCheckInsClick: () -> Unit = {},
    onTodayClick: () -> Unit = {},
    onAppearanceClick: () -> Unit = {},
    onChatClick: () -> Unit = {},
    onToolsClick: () -> Unit = {},
    onSecureScreen: (Boolean) -> Unit = {},
    onLockClick: () -> Unit = {},
    onDataClick: () -> Unit = {},
    onPrivacyClick: () -> Unit = {},
    onLicensesClick: () -> Unit = {}
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.settings_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            RowGroup(title = stringResource(R.string.settings_section_models)) {
                ListRow(
                    title = stringResource(R.string.providers_title),
                    supporting = stringResource(R.string.settings_providers_summary),
                    leadingIcon = R.drawable.ic_key,
                    trailing = { Chevron() },
                    onClick = onProvidersClick
                )
                if (state.helper.models.isNotEmpty()) {
                    val none = Choice<String?>(null, stringResource(R.string.model_chip_none))
                    val known = state.helper.models.any { it.ref == state.helper.defaultRef }
                    ChoiceRow(
                        title = stringResource(R.string.settings_default_model),
                        choices = (if (known) emptyList() else listOf(none)) + state.helper.models.map {
                            it.toChoice()
                        },
                        selected = state.helper.defaultRef.takeIf { known },
                        onSelect = { ref -> ref?.let(onDefaultModel) },
                        about = stringResource(R.string.settings_default_model_summary),
                        leadingIcon = R.drawable.ic_forum
                    )
                }
                val automatic =
                    Choice(
                        null,
                        stringResource(R.string.helper_automatic),
                        supporting = stringResource(R.string.helper_automatic_summary)
                    )
                ChoiceRow(
                    title = stringResource(R.string.helper_title),
                    choices = listOf(automatic) + state.helper.models.map { it.toChoice() },
                    selected = state.helper.selectedRef,
                    onSelect = onHelperModel,
                    about = stringResource(R.string.helper_summary),
                    leadingIcon = R.drawable.ic_tune
                )
                ListRow(
                    title = stringResource(R.string.modes_title),
                    supporting = stringResource(R.string.settings_modes_summary),
                    leadingIcon = R.drawable.ic_layers,
                    trailing = { Chevron() },
                    onClick = onModesClick
                )
                ListRow(
                    title = stringResource(R.string.usage_title),
                    supporting = stringResource(R.string.settings_usage_summary),
                    leadingIcon = R.drawable.ic_bar_chart,
                    trailing = { Chevron() },
                    onClick = onUsageClick
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_you)) {
                ListRow(
                    title = stringResource(R.string.profile_title),
                    supporting = stringResource(R.string.settings_profile_summary),
                    leadingIcon = R.drawable.ic_badge,
                    trailing = { Chevron() },
                    onClick = onProfileClick
                )
                ListRow(
                    title = stringResource(R.string.personas_title),
                    supporting = stringResource(R.string.settings_personas_summary),
                    leadingIcon = R.drawable.ic_person,
                    trailing = { Chevron() },
                    onClick = onPersonasClick
                )
                ListRow(
                    title = stringResource(R.string.memory_settings_title),
                    supporting = stringResource(R.string.settings_memory_summary),
                    leadingIcon = R.drawable.ic_neurology,
                    trailing = { Chevron() },
                    onClick = onMemoryClick
                )
                ListRow(
                    title = stringResource(R.string.checkins_title),
                    supporting = stringResource(R.string.settings_checkins_summary),
                    leadingIcon = R.drawable.ic_schedule,
                    trailing = { Chevron() },
                    onClick = onCheckInsClick
                )
                ListRow(
                    title = stringResource(R.string.today_settings_title),
                    supporting = stringResource(R.string.settings_today_summary),
                    leadingIcon = R.drawable.ic_menu_book,
                    trailing = { Chevron() },
                    onClick = onTodayClick
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_general)) {
                ListRow(
                    title = stringResource(R.string.appearance_title),
                    supporting = stringResource(R.string.settings_appearance_summary),
                    leadingIcon = R.drawable.ic_palette,
                    trailing = { Chevron() },
                    onClick = onAppearanceClick
                )
                ListRow(
                    title = stringResource(R.string.chat_settings_title),
                    supporting = stringResource(R.string.settings_chat_summary),
                    leadingIcon = R.drawable.ic_forum,
                    trailing = { Chevron() },
                    onClick = onChatClick
                )
                ListRow(
                    title = stringResource(R.string.settings_tools),
                    supporting = stringResource(R.string.settings_tools_summary),
                    leadingIcon = R.drawable.ic_build,
                    trailing = { Chevron() },
                    onClick = onToolsClick
                )
                ListRow(
                    title = stringResource(R.string.settings_language),
                    supporting = state.appLanguage ?: stringResource(R.string.settings_language_system),
                    leadingIcon = R.drawable.ic_language,
                    trailing = if (state.canChangeLanguage) ({ Chevron() }) else null,
                    onClick = if (state.canChangeLanguage) onLanguageClick else null
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_privacy)) {
                SwitchRow(
                    title = stringResource(R.string.settings_secure),
                    supporting = stringResource(R.string.settings_secure_summary),
                    leadingIcon = R.drawable.ic_visibility_off,
                    checked = state.secureScreen,
                    onChange = onSecureScreen
                )
                ListRow(
                    title = stringResource(R.string.lock_title),
                    supporting = stringResource(if (state.appLock) R.string.lock_on else R.string.lock_off),
                    leadingIcon = R.drawable.ic_fingerprint,
                    trailing = { Chevron() },
                    onClick = onLockClick
                )
                ListRow(
                    title = stringResource(R.string.data_title),
                    supporting = stringResource(R.string.settings_data_summary),
                    leadingIcon = R.drawable.ic_archive,
                    trailing = { Chevron() },
                    onClick = onDataClick
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_about)) {
                ListRow(
                    title = stringResource(R.string.privacy_title),
                    supporting = stringResource(R.string.settings_privacy_summary),
                    leadingIcon = R.drawable.ic_lock,
                    trailing = { Chevron() },
                    onClick = onPrivacyClick
                )
                ListRow(
                    title = stringResource(R.string.licenses_title),
                    leadingIcon = R.drawable.ic_description,
                    trailing = { Chevron() },
                    onClick = onLicensesClick
                )
                ListRow(
                    title = stringResource(R.string.settings_version),
                    supporting = state.versionName,
                    leadingIcon = R.drawable.ic_info
                )
            }
            if (onOpenGallery != null) {
                RowGroup(title = stringResource(R.string.settings_section_developer)) {
                    ListRow(
                        title = stringResource(R.string.settings_gallery),
                        supporting = stringResource(R.string.settings_gallery_summary),
                        leadingIcon = R.drawable.ic_visibility,
                        trailing = { Chevron() },
                        onClick = onOpenGallery
                    )
                }
            }
        }
    }
}

private fun Context.currentAppLanguage(): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val locales = getSystemService(LocaleManager::class.java).applicationLocales
    if (locales.isEmpty) return null
    val locale = locales[0]
    return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
}

private fun Context.openAppLanguageSettings() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val intent =
        Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
}
