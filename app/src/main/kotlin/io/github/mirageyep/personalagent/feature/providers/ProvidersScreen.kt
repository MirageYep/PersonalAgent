package io.github.mirageyep.personalagent.feature.providers

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.ActionItem
import io.github.mirageyep.personalagent.core.designsystem.component.ActionMenu
import io.github.mirageyep.personalagent.core.designsystem.component.ConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.EmptyState
import io.github.mirageyep.personalagent.core.designsystem.component.InlineButton
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.Status
import io.github.mirageyep.personalagent.core.designsystem.component.StatusPill
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.writeText
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProvidersRoute(
    onBack: () -> Unit,
    onAddFromPreset: (presetId: String) -> Unit,
    onAddCustom: (ApiFormat) -> Unit,
    onEdit: (providerId: String) -> Unit,
    onModels: (providerId: String) -> Unit,
    onImport: (payload: String) -> Unit,
    viewModel: ProvidersViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val resources by rememberUpdatedState(LocalResources.current)
    // What to test again once the local network is allowed, and whether with a prompt.
    var lanProviders by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var lanProbe by rememberSaveable { mutableStateOf(false) }
    val copiedText = stringResource(R.string.providers_link_copied)
    val tooLargeText = stringResource(R.string.import_error_too_large)

    val lanLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onLanPermissionResult(lanProviders, lanProbe, granted)
            lanProviders = emptyList()
        }
    val saveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingExport
            pendingExport = null
            if (uri != null && json != null) scope.launch { context.writeText(uri, json) }
        }
    val openLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    val text = context.readTextCapped(uri)
                    if (text == null) snackbar.showSnackbar(tooLargeText) else onImport(text)
                }
            }
        }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is ProvidersEvent.OpenModels -> onModels(e.providerId)

                is ProvidersEvent.Export -> pendingExport = e.json

                is ProvidersEvent.RequestLanPermission ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                        lanProviders = e.providerIds
                        lanProbe = e.probe
                        lanLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                    }

                is ProvidersEvent.Tested -> {
                    val text = resources.getString(R.string.providers_tested, e.connected, e.tested)
                    snackbar.currentSnackbarData?.dismiss()
                    scope.launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Long) }
                }
            }
        }
    }

    ProvidersScreen(
        state = state,
        onBack = onBack,
        onAddFromPreset = onAddFromPreset,
        onAddCustom = onAddCustom,
        onTest = viewModel::test,
        onTestAll = viewModel::testAll,
        onStopTests = viewModel::stopTests,
        onModels = onModels,
        onUse = viewModel::use,
        onEdit = onEdit,
        onDuplicate = { id, copyName -> viewModel.duplicate(id, copyName) },
        onExport = viewModel::export,
        onMove = viewModel::move,
        onDelete = viewModel::delete,
        onImportFile = { openLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        onImportPaste = {
            scope.launch {
                val text = clipboard.getClipEntry()?.clipData?.takeIf {
                    it.itemCount > 0
                }?.getItemAt(0)?.coerceToText(context)?.toString()
                onImport(text.orEmpty())
            }
        },
        snackbar = snackbar
    )

    pendingExport?.let { json ->
        ExportOptionsDialog(
            onSave = { saveLauncher.launch("cupcake-providers.json") },
            onShare = {
                pendingExport = null
                val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_TEXT, json)
                context.startActivity(Intent.createChooser(send, null))
            },
            onCopyLink = {
                pendingExport = null
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Cupcake", TransferCodec.toDeepLink(json))))
                    snackbar.showSnackbar(copiedText)
                }
            },
            onDismiss = { pendingExport = null }
        )
    }
}

@Composable
fun ProvidersScreen(
    state: ProvidersUiState,
    onBack: () -> Unit,
    onAddFromPreset: (String) -> Unit,
    onAddCustom: (ApiFormat) -> Unit,
    onTest: (String) -> Unit,
    onTestAll: () -> Unit,
    onStopTests: () -> Unit,
    onModels: (String) -> Unit,
    onUse: (String) -> Unit,
    onEdit: (String) -> Unit,
    onDuplicate: (id: String, copyName: String) -> Unit,
    onExport: (String?) -> Unit,
    onMove: (id: String, up: Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onImportFile: () -> Unit,
    onImportPaste: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    initiallyAdding: Boolean = false
) {
    var adding by rememberSaveable { mutableStateOf(initiallyAdding) }
    var deleting by remember { mutableStateOf<ProviderCardUi?>(null) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PaTopBar(title = stringResource(R.string.providers_title), onBack = onBack, actions = {
                IconButton(onClick = { adding = true }) {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.providers_add)
                    )
                }
            })
        }
    ) { padding ->
        if (!state.loading && state.cards.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    icon = R.drawable.ic_key,
                    title = stringResource(R.string.providers_empty_title),
                    body = stringResource(R.string.providers_empty_body),
                    action = {
                        Button(onClick = { adding = true }) { Text(stringResource(R.string.providers_add)) }
                    }
                )
                TextButton(onClick = onImportFile) { Text(stringResource(R.string.providers_import)) }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = Spacing.screenCompact,
                    end = Spacing.screenCompact,
                    bottom = Spacing.xxl
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
                modifier = Modifier.padding(padding).fillMaxSize()
            ) {
                item {
                    Row(
                        Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text =
                                state.defaultModelName?.let { stringResource(R.string.providers_default_model, it) }
                                    ?: stringResource(R.string.providers_no_default),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.testingAll) {
                            InlineButton(onClick = onStopTests, edge = Alignment.End) {
                                Text(stringResource(R.string.composer_stop))
                            }
                        } else if (state.canTestAll) {
                            InlineButton(onClick = onTestAll, edge = Alignment.End) {
                                Text(stringResource(R.string.providers_test_all))
                            }
                        }
                    }
                }
                items(state.cards, key = { it.id }) { card ->
                    val index = state.cards.indexOf(card)
                    val copyName = stringResource(R.string.providers_copy_name, card.name)
                    ProviderCard(
                        card = card,
                        now = state.now,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.cards.lastIndex,
                        onTest = { onTest(card.id) },
                        onModels = { onModels(card.id) },
                        onUse = { onUse(card.id) },
                        onEdit = { onEdit(card.id) },
                        onDuplicate = { onDuplicate(card.id, copyName) },
                        onExport = { onExport(card.id) },
                        onMove = { up -> onMove(card.id, up) },
                        onDelete = { deleting = card }
                    )
                }
                item {
                    Row(
                        Modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s)
                    ) {
                        OutlinedButton(onClick = onImportFile) {
                            Icon(
                                painterResource(R.drawable.ic_download),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(stringResource(R.string.providers_import), Modifier.padding(start = Spacing.s))
                        }
                        OutlinedButton(onClick = { onExport(null) }) {
                            Icon(
                                painterResource(R.drawable.ic_upload),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(stringResource(R.string.providers_export_all), Modifier.padding(start = Spacing.s))
                        }
                    }
                }
            }
        }
    }
    if (adding) {
        CupcakeSheet(onDismiss = { adding = false }) {
            AddProviderContent(
                presets = state.presets,
                onPreset = {
                    adding = false
                    onAddFromPreset(it)
                },
                onCustom = {
                    adding = false
                    onAddCustom(it)
                },
                onImportFile = {
                    adding = false
                    onImportFile()
                },
                onImportPaste = {
                    adding = false
                    onImportPaste()
                }
            )
        }
    }
    deleting?.let { card ->
        ConfirmDialog(
            title = stringResource(R.string.providers_delete_title, card.name),
            text = stringResource(R.string.providers_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                deleting = null
                onDelete(card.id)
            },
            onDismiss = { deleting = null },
            destructive = true
        )
    }
}

@Composable
fun ProviderCard(
    card: ProviderCardUi,
    now: Long,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onTest: () -> Unit,
    onModels: () -> Unit,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onMove: (up: Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menu by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.widthIn(max = Spacing.contentMaxWidth).fillMaxWidth()
    ) {
        Column(Modifier.padding(start = Spacing.l, end = Spacing.xs, top = Spacing.m, bottom = Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    card.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                if (card.active) {
                    Tag(
                        stringResource(R.string.providers_active),
                        emphasized = true,
                        modifier = Modifier.padding(end = Spacing.m)
                    )
                }
            }
            Text(
                "${card.host} · ${stringResource(card.format.labelRes())}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = Spacing.s, end = Spacing.m)
            ) {
                Text(
                    pluralStringResource(R.plurals.providers_model_count, card.modelCount, card.modelCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (card.needsKey) StatusPill(Status.Warning, stringResource(R.string.providers_needs_key))
                card.lastTest?.let { TestResultPill(it, now) }
                    ?: StatusPill(Status.Neutral, stringResource(R.string.providers_not_tested))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                InlineButton(onClick = onTest, enabled = !card.testing) {
                    if (card.testing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(Spacing.s))
                    }
                    Text(stringResource(R.string.providers_test))
                }
                InlineButton(onClick = onModels) { Text(stringResource(R.string.providers_models)) }
                // The active card already says so.
                if (!card.active) InlineButton(onClick = onUse) { Text(stringResource(R.string.providers_use)) }
                Spacer(Modifier.weight(1f))
                // The menu opens at its button.
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(
                            painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.providers_more, card.name)
                        )
                    }
                    ActionMenu(menu, { menu = false }) {
                        @Composable
                        fun item(label: Int, icon: Int, destructive: Boolean = false, onClick: () -> Unit) = ActionItem(
                            label = stringResource(label),
                            onClick = {
                                menu = false
                                onClick()
                            },
                            icon = icon,
                            destructive = destructive
                        )
                        item(R.string.action_edit, R.drawable.ic_edit, onClick = onEdit)
                        item(R.string.providers_duplicate, R.drawable.ic_content_copy, onClick = onDuplicate)
                        item(R.string.providers_export, R.drawable.ic_upload, onClick = onExport)
                        if (canMoveUp) item(R.string.action_move_up, R.drawable.ic_arrow_upward) { onMove(true) }
                        if (canMoveDown) item(R.string.action_move_down, R.drawable.ic_arrow_downward) { onMove(false) }
                        item(R.string.action_delete, R.drawable.ic_delete, destructive = true, onClick = onDelete)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportOptionsDialog(
    onSave: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                Text(stringResource(R.string.export_body), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(Spacing.m))
                TextButton(onClick = onSave) { Text(stringResource(R.string.export_save_file)) }
                TextButton(onClick = onShare) { Text(stringResource(R.string.export_share)) }
                TextButton(onClick = onCopyLink) { Text(stringResource(R.string.export_copy_link)) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Reads at most 64 KB (the import cap); null when the file is larger or unreadable. */
private suspend fun Context.readTextCapped(uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            while (out.size() <= TransferCodec.MAX_DECODED_BYTES) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
            if (out.size() > TransferCodec.MAX_DECODED_BYTES) null else String(out.toByteArray(), Charsets.UTF_8)
        }
    }.getOrNull()
}
