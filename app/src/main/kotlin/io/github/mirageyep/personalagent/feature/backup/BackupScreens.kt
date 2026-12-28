package io.github.mirageyep.personalagent.feature.backup

import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.CupcakeSheet
import io.github.mirageyep.personalagent.core.designsystem.component.ListRow
import io.github.mirageyep.personalagent.core.designsystem.component.PaTopBar
import io.github.mirageyep.personalagent.core.designsystem.component.PageColumn
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.core.designsystem.component.SectionHeader
import io.github.mirageyep.personalagent.core.designsystem.component.SwitchRow
import io.github.mirageyep.personalagent.core.designsystem.component.TypedConfirmDialog
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.ui.dateTime
import io.github.mirageyep.personalagent.core.ui.deleteDocument
import io.github.mirageyep.personalagent.domain.backup.BackupError
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun DataRoute(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val resolver = context.contentResolver
    val snackbar = remember { SnackbarHostState() }
    var withImages by rememberSaveable { mutableStateOf(false) }
    val jsonExport =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                viewModel.export(false, BuildConfig.VERSION_NAME) { resolver.openOutputStream(uri, "wt") }
            }
        }
    val zipExport =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) {
                viewModel.export(true, BuildConfig.VERSION_NAME) { resolver.openOutputStream(uri, "wt") }
            }
        }
    val encryptedExport =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri == null) {
                viewModel.dropKey()
            } else {
                viewModel.exportEncrypted(
                    withImages,
                    BuildConfig.VERSION_NAME,
                    delete = { context.deleteDocument(uri) }
                ) { resolver.openOutputStream(uri, "wt") }
            }
        }
    LaunchedEffect(state.choosePlace) {
        if (state.choosePlace) {
            viewModel.placeAsked()
            encryptedExport.launch("${backupName()}.cupcake")
        }
    }
    val pick = restoreFlow(viewModel, snackbar)
    DataScreen(
        busy = state.busy,
        withImages = withImages,
        onWithImages = { withImages = it },
        encrypt = state.encrypt,
        onEncrypt = viewModel::setEncrypt,
        onExport = {
            when {
                state.encrypt -> viewModel.askNewPassphrase()
                withImages -> zipExport.launch("${backupName()}.zip")
                else -> jsonExport.launch("${backupName()}.json")
            }
        },
        onImport = pick,
        onDelete = { viewModel.deleteEverything() },
        onBack = onBack,
        snackbar = snackbar
    )
}

private fun backupName() = "cupcake-backup-${LocalDate.now()}"

/**
 * Picks a backup, asks for its passphrase if it has one, shows what is in it and restores it after a confirmation. Returns the function that starts this.
 * Results are announced in [snackbar].
 */
@Composable
fun restoreFlow(viewModel: BackupViewModel, snackbar: SnackbarHostState, onRestored: () -> Unit = {}): () -> Unit {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val resources by rememberUpdatedState(LocalResources.current)
    val currentOnRestored by rememberUpdatedState(onRestored)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.open { resolver.openInputStream(uri) }
        }
    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            if (event is BackupEvent.Restored) currentOnRestored()
            snackbar.showSnackbar(event.message(resources))
        }
    }
    state.asking?.let { ask ->
        CupcakeSheet(onDismiss = viewModel::dismissPassphrase, secure = true) { close ->
            PassphraseContent(ask, state.busy, onSubmit = viewModel::usePassphrase, onCancel = close)
        }
    }
    state.preview?.let { preview ->
        CupcakeSheet(onDismiss = viewModel::dismissRestore) { close ->
            RestoreContent(
                preview,
                onReplaceSettings = { viewModel.setReplaceSettings(it) },
                onConfirm = viewModel::restore,
                onCancel = close
            )
        }
    }
    // Some file managers give a .json file an unexpected type.
    return { picker.launch(arrayOf("application/json", "application/zip", "text/plain", "application/octet-stream")) }
}

private fun BackupEvent.message(resources: Resources): String = when (this) {
    BackupEvent.Exported -> resources.getString(R.string.backup_exported)

    BackupEvent.ExportFailed -> resources.getString(R.string.thread_export_failed)

    BackupEvent.NotSaved -> resources.getString(R.string.backup_not_saved)

    is BackupEvent.Restored -> {
        val threads = resources.getQuantityString(R.plurals.backup_threads, threads, threads)
        val memories = resources.getQuantityString(R.plurals.backup_memories, memories, memories)
        resources.getString(R.string.backup_restored, threads, memories)
    }

    BackupEvent.RestoreFailed -> resources.getString(R.string.backup_restore_failed)

    is BackupEvent.OpenFailed ->
        resources.getString(
            when (error) {
                BackupError.NOT_A_BACKUP -> R.string.backup_error_other
                BackupError.NEWER_VERSION -> R.string.backup_error_newer
                BackupError.DAMAGED -> R.string.backup_error_damaged
                BackupError.TOO_LARGE -> R.string.backup_error_large
                BackupError.UNREADABLE -> R.string.backup_error_unreadable
            }
        )
}

@Composable
fun DataScreen(
    busy: Boolean,
    withImages: Boolean,
    onWithImages: (Boolean) -> Unit,
    encrypt: Boolean,
    onEncrypt: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() }
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { PaTopBar(title = stringResource(R.string.data_title), onBack = onBack) }
    ) { padding ->
        PageColumn(padding) {
            if (busy) {
                val label = stringResource(R.string.data_working)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = label })
            }
            RowGroup(title = stringResource(R.string.data_backup)) {
                ListRow(
                    title = stringResource(R.string.data_export),
                    supporting = stringResource(
                        if (encrypt) R.string.data_export_summary_encrypted else R.string.data_export_summary
                    ),
                    leadingIcon = R.drawable.ic_upload,
                    onClick = { if (!busy) onExport() }
                )
                SwitchRow(
                    title = stringResource(R.string.data_images),
                    supporting = stringResource(
                        if (encrypt) R.string.data_images_summary_encrypted else R.string.data_images_summary
                    ),
                    leadingIcon = R.drawable.ic_image,
                    checked = withImages,
                    onChange = onWithImages
                )
                SwitchRow(
                    title = stringResource(R.string.data_encrypt),
                    supporting = stringResource(R.string.data_encrypt_summary),
                    leadingIcon = R.drawable.ic_lock,
                    checked = encrypt,
                    onChange = onEncrypt
                )
                ListRow(
                    title = stringResource(R.string.data_import),
                    supporting = stringResource(R.string.data_import_summary),
                    leadingIcon = R.drawable.ic_download,
                    onClick = { if (!busy) onImport() }
                )
            }
            RowGroup(title = stringResource(R.string.data_delete_section)) {
                ListRow(
                    title = stringResource(R.string.data_delete),
                    supporting = stringResource(R.string.data_delete_summary),
                    leadingIcon = R.drawable.ic_delete,
                    onClick = { if (!busy) deleting = true }
                )
            }
        }
    }
    if (deleting) {
        TypedConfirmDialog(
            title = stringResource(R.string.data_delete_title),
            text = stringResource(R.string.data_delete_body),
            word = stringResource(R.string.data_delete_word),
            confirmLabel = stringResource(R.string.data_delete),
            onConfirm = {
                deleting = false
                onDelete()
            },
            onDismiss = { deleting = false }
        )
    }
}

@Composable
fun RestoreContent(
    preview: RestorePreview,
    onReplaceSettings: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault()
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xl)) {
        Column(
            Modifier.padding(horizontal = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.s)
        ) {
            Text(
                stringResource(R.string.restore_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }
            )
            if (preview.exportedAt != null) {
                val date = dateTime(LocalContext.current, preview.exportedAt.toEpochMilli(), zone)
                Text(
                    stringResource(R.string.restore_date, date),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val counts =
                listOf(
                    R.plurals.backup_threads to preview.threads,
                    R.plurals.backup_memories to preview.memories,
                    R.plurals.backup_personas to preview.personas,
                    R.plurals.backup_images to preview.images
                ).filterIndexed { i, (_, count) -> i == 0 || count > 0 }
            Text(
                counts.map { (text, n) -> pluralStringResource(text, n, n) }.joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (preview.providers.isNotEmpty()) {
            SectionHeader(stringResource(R.string.restore_providers), Modifier.padding(horizontal = Spacing.l))
            preview.providers.forEach { (name, host) ->
                ListRow(title = name, supporting = host, leadingIcon = R.drawable.ic_dns)
            }
            Text(
                stringResource(R.string.restore_keys),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.l)
            )
        }
        SwitchRow(
            title = stringResource(R.string.restore_settings),
            supporting = stringResource(R.string.restore_settings_summary),
            checked = preview.replaceSettings,
            onChange = onReplaceSettings,
            modifier = Modifier.padding(top = Spacing.s)
        )
        Text(
            stringResource(R.string.restore_keeps),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s)
        )
        Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l)) {
            Text(stringResource(R.string.restore_confirm))
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l)) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}
