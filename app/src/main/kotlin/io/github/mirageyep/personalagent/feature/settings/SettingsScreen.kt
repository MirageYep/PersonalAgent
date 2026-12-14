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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

data class SettingsUiState(
    /** Display name of the per-app language, or null when following the system. */
    val appLanguage: String?,
    /** Per-app language settings exist from Android 13. */
    val canChangeLanguage: Boolean,
    val versionName: String
)

@Composable
fun SettingsRoute(onBack: () -> Unit, onOpenProviders: () -> Unit, onOpenGallery: (() -> Unit)?) {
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
        state = state,
        onBack = onBack,
        onProvidersClick = onOpenProviders,
        onLanguageClick = { context.openAppLanguageSettings() },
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
    modifier: Modifier = Modifier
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
            SectionHeader(stringResource(R.string.settings_section_general), Modifier.padding(horizontal = Spacing.l))
            ListRow(
                title = stringResource(R.string.settings_language),
                supporting = state.appLanguage ?: stringResource(R.string.settings_language_system),
                leadingIcon = R.drawable.ic_language,
                trailing = if (state.canChangeLanguage) ({ Chevron() }) else null,
                onClick = if (state.canChangeLanguage) onLanguageClick else null
            )
            SectionHeader(stringResource(R.string.settings_section_about), Modifier.padding(horizontal = Spacing.l))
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
                    leadingIcon = R.drawable.ic_palette,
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
