package io.github.mirageyep.personalagent.feature.settings

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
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

/** Everything that Settings opens. */
enum class SettingsPage {
    PROVIDERS,
    MODES,
    USAGE,
    PROFILE,
    PERSONAS,
    MEMORY,
    CHECK_INS,
    TODAY,
    APPEARANCE,
    CHAT,
    TOOLS,
    LOCK,
    DATA,
    PRIVACY,
    LICENSES,

    /** Only in debug builds. */
    GALLERY
}

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    /** The page that is open beside Settings. */
    selected: SettingsPage? = null,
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
        onOpen = onOpen,
        selected = selected,
        onHelperModel = { viewModel.setHelper(it) },
        onDefaultModel = { viewModel.setDefaultModel(it) },
        onLanguageClick = { context.openAppLanguageSettings() },
        onSecureScreen = { on -> viewModel.edit { it.copy(secureScreen = on) } },
        gallery = BuildConfig.DEBUG
    )
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
    selected: SettingsPage? = null,
    onHelperModel: (String?) -> Unit = {},
    onDefaultModel: (String) -> Unit = {},
    onLanguageClick: () -> Unit = {},
    onSecureScreen: (Boolean) -> Unit = {},
    /** Shows the row of the design gallery. */
    gallery: Boolean = false
) {
    Scaffold(
        modifier = modifier,
        topBar = { PaTopBar(title = stringResource(R.string.settings_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            RowGroup(title = stringResource(R.string.settings_section_models)) {
                PageRow(
                    page = SettingsPage.PROVIDERS,
                    title = stringResource(R.string.providers_title),
                    supporting = stringResource(R.string.settings_providers_summary),
                    icon = R.drawable.ic_key,
                    selected = selected,
                    onOpen = onOpen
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
                PageRow(
                    page = SettingsPage.MODES,
                    title = stringResource(R.string.modes_title),
                    supporting = stringResource(R.string.settings_modes_summary),
                    icon = R.drawable.ic_layers,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.USAGE,
                    title = stringResource(R.string.usage_title),
                    supporting = stringResource(R.string.settings_usage_summary),
                    icon = R.drawable.ic_bar_chart,
                    selected = selected,
                    onOpen = onOpen
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_you)) {
                PageRow(
                    page = SettingsPage.PROFILE,
                    title = stringResource(R.string.profile_title),
                    supporting = stringResource(R.string.settings_profile_summary),
                    icon = R.drawable.ic_badge,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.PERSONAS,
                    title = stringResource(R.string.personas_title),
                    supporting = stringResource(R.string.settings_personas_summary),
                    icon = R.drawable.ic_person,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.MEMORY,
                    title = stringResource(R.string.memory_settings_title),
                    supporting = stringResource(R.string.settings_memory_summary),
                    icon = R.drawable.ic_neurology,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.CHECK_INS,
                    title = stringResource(R.string.checkins_title),
                    supporting = stringResource(R.string.settings_checkins_summary),
                    icon = R.drawable.ic_schedule,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.TODAY,
                    title = stringResource(R.string.today_settings_title),
                    supporting = stringResource(R.string.settings_today_summary),
                    icon = R.drawable.ic_menu_book,
                    selected = selected,
                    onOpen = onOpen
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_general)) {
                PageRow(
                    page = SettingsPage.APPEARANCE,
                    title = stringResource(R.string.appearance_title),
                    supporting = stringResource(R.string.settings_appearance_summary),
                    icon = R.drawable.ic_palette,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.CHAT,
                    title = stringResource(R.string.chat_settings_title),
                    supporting = stringResource(R.string.settings_chat_summary),
                    icon = R.drawable.ic_forum,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.TOOLS,
                    title = stringResource(R.string.settings_tools),
                    supporting = stringResource(R.string.settings_tools_summary),
                    icon = R.drawable.ic_build,
                    selected = selected,
                    onOpen = onOpen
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
                PageRow(
                    page = SettingsPage.LOCK,
                    title = stringResource(R.string.lock_title),
                    supporting = stringResource(if (state.appLock) R.string.lock_on else R.string.lock_off),
                    icon = R.drawable.ic_fingerprint,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.DATA,
                    title = stringResource(R.string.data_title),
                    supporting = stringResource(R.string.settings_data_summary),
                    icon = R.drawable.ic_archive,
                    selected = selected,
                    onOpen = onOpen
                )
            }
            RowGroup(title = stringResource(R.string.settings_section_about)) {
                PageRow(
                    page = SettingsPage.PRIVACY,
                    title = stringResource(R.string.privacy_title),
                    supporting = stringResource(R.string.settings_privacy_summary),
                    icon = R.drawable.ic_lock,
                    selected = selected,
                    onOpen = onOpen
                )
                PageRow(
                    page = SettingsPage.LICENSES,
                    title = stringResource(R.string.licenses_title),
                    icon = R.drawable.ic_description,
                    selected = selected,
                    onOpen = onOpen
                )
                ListRow(
                    title = stringResource(R.string.settings_version),
                    supporting = state.versionName,
                    leadingIcon = R.drawable.ic_info
                )
            }
            if (gallery) {
                RowGroup(title = stringResource(R.string.settings_section_developer)) {
                    PageRow(
                        page = SettingsPage.GALLERY,
                        title = stringResource(R.string.settings_gallery),
                        supporting = stringResource(R.string.settings_gallery_summary),
                        icon = R.drawable.ic_visibility,
                        selected = selected,
                        onOpen = onOpen
                    )
                }
            }
        }
    }
}

/** Opens a page of its own. */
@Composable
private fun PageRow(
    page: SettingsPage,
    title: String,
    @DrawableRes icon: Int,
    selected: SettingsPage?,
    onOpen: (SettingsPage) -> Unit,
    supporting: String? = null
) = ListRow(
    title = title,
    supporting = supporting,
    leadingIcon = icon,
    trailing = { Chevron() },
    selected = page == selected,
    onClick = { onOpen(page) }
)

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
