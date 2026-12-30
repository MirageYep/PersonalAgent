package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageList
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.SecureWindow
import io.github.mirageyep.personalagent.domain.provider.ExportedProvider
import io.github.mirageyep.personalagent.domain.provider.ImportError
import io.github.mirageyep.personalagent.domain.provider.ImportResult
import io.github.mirageyep.personalagent.domain.provider.ImportWarning

@Composable
fun ImportRoute(id: String, onClose: () -> Unit, onImported: (fetchModelsOf: String?) -> Unit) {
    val viewModel = hiltViewModel<ImportViewModel, ImportViewModel.Factory> { it.create(id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imported by rememberUpdatedState(onImported)
    LaunchedEffect(viewModel) { viewModel.doneFlow.collect { imported(it) } }
    SecureWindow(enabled = (state.result as? ImportResult.Ok)?.key != null)
    ImportScreen(state, onClose = onClose, onSaveKey = viewModel::setSaveKey, onConfirm = viewModel::confirm)
}

@Composable
fun ImportScreen(
    state: ImportUiState,
    onClose: () -> Unit,
    onSaveKey: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(modifier = modifier, topBar = {
        PaTopBar(stringResource(R.string.import_title))
    }) { padding ->
        when (val r = state.result) {
            // For a moment, while the presets are read.
            null -> Unit

            is ImportResult.Failed ->
                Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(
                        icon = R.drawable.ic_info,
                        title = stringResource(R.string.import_failed_title),
                        body = stringResource(r.error.messageRes()),
                        action = { Button(onClick = onClose) { Text(stringResource(R.string.action_close)) } }
                    )
                }

            is ImportResult.Ok ->
                PageList(
                    padding,
                    contentPadding = PaddingValues(horizontal = Spacing.screenCompact, vertical = Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    item {
                        Text(
                            stringResource(if (r.key == null) R.string.import_body else R.string.import_body_key),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    items(r.previews) { p ->
                        val saved = r.key != null && state.saveKey
                        ImportCard(
                            p.provider,
                            warnings = if (saved) p.warnings - ImportWarning.NEEDS_KEY else p.warnings,
                            addresses = r.addresses
                        )
                    }
                    r.key?.let { key ->
                        item {
                            RowGroup {
                                SwitchRow(
                                    title = stringResource(R.string.import_key),
                                    supporting = "••••" + key.last4,
                                    checked = state.saveKey,
                                    onChange = onSaveKey,
                                    enabled = !state.importing
                                )
                            }
                        }
                    }
                    if (state.keyFailed) {
                        item {
                            Text(
                                stringResource(R.string.import_key_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                    item {
                        Button(onClick = onConfirm, enabled = !state.importing, modifier = Modifier.fillMaxWidth()) {
                            Text(pluralStringResource(R.plurals.import_confirm, r.previews.size, r.previews.size))
                        }
                    }
                }
        }
    }
}

@Composable
private fun ImportCard(p: ExportedProvider, warnings: Set<ImportWarning>, addresses: Int) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium)
            Text(
                "${ModelFormat.host(p.baseUrl)} · ${stringResource(p.apiFormat.labelRes())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (addresses > 1) {
                Text(
                    stringResource(R.string.import_addresses, addresses),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                pluralStringResource(R.plurals.providers_model_count, p.models.size, p.models.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (warnings.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    warnings.forEach { w ->
                        val status =
                            when (w) {
                                ImportWarning.INSECURE_HTTP, ImportWarning.INVALID_URL -> Status.Error

                                ImportWarning.LAN_HOST,
                                ImportWarning.SECRET_HEADER_NEEDS_VALUE,
                                ImportWarning.NEEDS_KEY,
                                ImportWarning.BAD_KEY,
                                ImportWarning.GEMINI_RELAY
                                -> Status.Warning
                            }
                        StatusPill(status, stringResource(w.messageRes()))
                    }
                }
            }
        }
    }
}

private fun ImportWarning.messageRes(): Int = when (this) {
    ImportWarning.INSECURE_HTTP -> R.string.import_warn_http
    ImportWarning.INVALID_URL -> R.string.import_warn_invalid_url
    ImportWarning.LAN_HOST -> R.string.import_warn_lan
    ImportWarning.SECRET_HEADER_NEEDS_VALUE -> R.string.import_warn_secret_header
    ImportWarning.NEEDS_KEY -> R.string.import_warn_key
    ImportWarning.BAD_KEY -> R.string.import_warn_bad_key
    ImportWarning.GEMINI_RELAY -> R.string.import_warn_gemini
}

fun ImportError.messageRes(): Int = when (this) {
    ImportError.EMPTY -> R.string.import_error_empty
    ImportError.NOT_JSON -> R.string.import_error_not_json
    ImportError.WRONG_TYPE -> R.string.import_error_wrong_type
    ImportError.UNSUPPORTED_VERSION -> R.string.import_error_version
    ImportError.TOO_LARGE -> R.string.import_error_too_large
    ImportError.BAD_LINK -> R.string.import_error_bad_link
    ImportError.NO_PROVIDERS -> R.string.import_error_no_providers
    ImportError.GONE -> R.string.import_error_gone
    ImportError.NOT_PROVIDER -> R.string.import_error_not_provider
    ImportError.UNSUPPORTED_LINK -> R.string.import_error_ccswitch
}
