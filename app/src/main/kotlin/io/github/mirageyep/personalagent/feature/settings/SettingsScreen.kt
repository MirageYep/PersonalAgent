package io.github.mirageyep.personalagent.feature.settings

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.feature.personas.ChoiceRow

data class SettingsUiState(
    /** Display name of the per-app language, or null when following the system. */
    val appLanguage: String?,
    /** Per-app language settings exist from Android 13. */
    val canChangeLanguage: Boolean,
    val versionName: String,
    val helper: HelperModelState = HelperModelState(),
    val secureScreen: Boolean = false
)

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenData: () -> Unit,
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
        state = state.copy(helper = helper, secureScreen = settings?.secureScreen == true),
        onBack = onBack,
        onProvidersClick = onOpenProviders,
        onHelperModel = { viewModel.setHelper(it) },
        onPersonasClick = onOpenPersonas,
        onMemoryClick = onOpenMemory,
        onLanguageClick = { context.openAppLanguageSettings() },
        onAppearanceClick = onOpenAppearance,
        onChatClick = onOpenChatSettings,
        onSecureScreen = { on -> viewModel.edit { it.copy(secureScreen = on) } },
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
    onPersonasClick: () -> Unit = {},
    onMemoryClick: () -> Unit = {},
    onAppearanceClick: () -> Unit = {},
    onChatClick: () -> Unit = {},
    onSecureScreen: (Boolean) -> Unit = {},
    onDataClick: () -> Unit = {},
    onPrivacyClick: () -> Unit = {},
    onLicensesClick: () -> Unit = {}
) {
    Scaffold(modifier = modifier, topBar = {
        PaTopBar(title = stringResource(R.string.settings_title), onBack = onBack)
    }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_section_models), Modifier.padding(horizontal = Spacing.l))
            ListRow(
                title = stringResource(R.string.providers_title),
                supporting = stringResource(R.string.settings_providers_summary),
                leadingIcon = R.drawable.ic_key,
                trailing = { Chevron() },
                onClick = onProvidersClick
            )
            val automatic = stringResource(R.string.helper_automatic)
            ChoiceRow(
                title = stringResource(R.string.helper_title),
                value = state.helper.models.firstOrNull { it.ref == state.helper.selectedRef }?.name ?: automatic,
                supporting = stringResource(R.string.helper_summary),
                leadingIcon = R.drawable.ic_tune,
                options =
                    listOf(null to automatic) + state.helper.models.map { it.ref to "${it.name} · ${it.providerName}" },
                onSelect = onHelperModel
            )
            SectionHeader(stringResource(R.string.settings_section_you), Modifier.padding(horizontal = Spacing.l))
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
            SectionHeader(stringResource(R.string.settings_section_general), Modifier.padding(horizontal = Spacing.l))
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
                title = stringResource(R.string.settings_language),
                supporting = state.appLanguage ?: stringResource(R.string.settings_language_system),
                leadingIcon = R.drawable.ic_language,
                trailing = if (state.canChangeLanguage) ({ Chevron() }) else null,
                onClick = if (state.canChangeLanguage) onLanguageClick else null
            )
            SectionHeader(stringResource(R.string.settings_section_privacy), Modifier.padding(horizontal = Spacing.l))
            SwitchRow(
                title = stringResource(R.string.settings_secure),
                supporting = stringResource(R.string.settings_secure_summary),
                leadingIcon = R.drawable.ic_visibility_off,
                checked = state.secureScreen,
                onChange = onSecureScreen
            )
            ListRow(
                title = stringResource(R.string.data_title),
                supporting = stringResource(R.string.settings_data_summary),
                leadingIcon = R.drawable.ic_archive,
                trailing = { Chevron() },
                onClick = onDataClick
            )
            SectionHeader(stringResource(R.string.settings_section_about), Modifier.padding(horizontal = Spacing.l))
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
            if (onOpenGallery != null) {
                SectionHeader(
                    stringResource(R.string.settings_section_developer),
                    Modifier.padding(horizontal = Spacing.l)
                )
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

@Composable
private fun Chevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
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
