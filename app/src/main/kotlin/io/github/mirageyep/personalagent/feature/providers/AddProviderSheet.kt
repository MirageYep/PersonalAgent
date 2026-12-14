package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ProviderPreset

/** Content of the "Add a provider" sheet: searchable presets, custom endpoints and import. */
@Composable
fun AddProviderContent(
    presets: List<ProviderPreset>,
    onPreset: (String) -> Unit,
    onCustom: (ApiFormat) -> Unit,
    onImportFile: () -> Unit,
    onImportPaste: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val (custom, regular) = presets.filter {
        it.apiFormat in SupportedFormats
    }.partition { it.id.startsWith("custom-") }
    val shown = regular.filter {
        q.isEmpty() || it.name.contains(q, ignoreCase = true) ||
            it.baseUrl.contains(q, ignoreCase = true)
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
        Text(
            stringResource(R.string.add_provider_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = Spacing.l)
        )
        Text(
            stringResource(R.string.today_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs)
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            placeholder = { Text(stringResource(R.string.add_provider_search)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s)
        )
        SectionHeader(stringResource(R.string.add_provider_presets), Modifier.padding(horizontal = Spacing.l))
        shown.forEach { p ->
            val format = stringResource(p.apiFormat.labelRes())
            ListRow(
                title = p.name,
                supporting = if (p.isLocal) {
                    stringResource(
                        R.string.add_provider_local,
                        format
                    )
                } else {
                    "${ModelFormat.host(p.baseUrl)} · $format"
                },
                leadingIcon = if (p.isLocal) R.drawable.ic_lan else R.drawable.ic_dns,
                onClick = { onPreset(p.id) }
            )
        }
        if (shown.isEmpty()) {
            Text(
                stringResource(R.string.add_provider_no_match),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
            )
        }
        SectionHeader(stringResource(R.string.add_provider_custom), Modifier.padding(horizontal = Spacing.l))
        val customOpenAi = custom.firstOrNull { it.apiFormat == ApiFormat.OPENAI_CHAT }
        val customAnthropic = custom.firstOrNull { it.apiFormat == ApiFormat.ANTHROPIC_MESSAGES }
        ListRow(
            title = stringResource(R.string.add_provider_custom_openai),
            supporting = stringResource(R.string.add_provider_custom_openai_summary),
            leadingIcon = R.drawable.ic_tune,
            onClick = { customOpenAi?.let { onPreset(it.id) } ?: onCustom(ApiFormat.OPENAI_CHAT) }
        )
        ListRow(
            title = stringResource(R.string.add_provider_custom_anthropic),
            supporting = stringResource(R.string.add_provider_custom_anthropic_summary),
            leadingIcon = R.drawable.ic_tune,
            onClick = { customAnthropic?.let { onPreset(it.id) } ?: onCustom(ApiFormat.ANTHROPIC_MESSAGES) }
        )
        SectionHeader(stringResource(R.string.add_provider_import), Modifier.padding(horizontal = Spacing.l))
        ListRow(
            title = stringResource(R.string.add_provider_import_file),
            leadingIcon = R.drawable.ic_download,
            onClick = onImportFile
        )
        ListRow(
            title = stringResource(R.string.add_provider_import_paste),
            supporting = stringResource(R.string.add_provider_import_paste_summary),
            leadingIcon = R.drawable.ic_content_paste,
            onClick = onImportPaste
        )
    }
}
