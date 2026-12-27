package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.QrCodeImage
import io.github.mirageyep.personalagent.core.designsystem.component.SheetTitle
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.qr.QrCode

/** The ways out for an export. [fitsQrCode] is false when its link is too long for a code. */
@Composable
fun ExportOptionsDialog(
    fitsQrCode: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onShowQrCode: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.export_body), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.size(Spacing.m))
                TextButton(onClick = onSave) { Text(stringResource(R.string.export_save_file)) }
                TextButton(onClick = onShare) { Text(stringResource(R.string.export_share)) }
                TextButton(onClick = onCopyLink) { Text(stringResource(R.string.export_copy_link)) }
                TextButton(onClick = onShowQrCode, enabled = fitsQrCode) { Text(stringResource(R.string.export_qr)) }
                if (!fitsQrCode) {
                    Text(
                        stringResource(R.string.export_qr_too_long),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.m)
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Content of the sheet with the import link as a QR code. */
@Composable
fun ExportQrContent(code: QrCode, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SheetTitle(stringResource(R.string.export_qr_title))
        QrCodeImage(code, stringResource(R.string.export_qr_cd), Modifier.padding(horizontal = Spacing.l))
        Text(
            stringResource(R.string.export_qr_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l).padding(top = Spacing.l)
        )
    }
}
