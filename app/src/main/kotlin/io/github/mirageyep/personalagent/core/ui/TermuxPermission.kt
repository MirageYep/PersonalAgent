package io.github.mirageyep.personalagent.core.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/** Termux's permission for running commands; declared by Termux as dangerous, so it is asked for at runtime. */
const val TERMUX_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"
private const val TERMUX_PACKAGE = "com.termux"

/** Asks for permission to run commands in Termux. Returns a function that shows the system dialog. */
@Composable
fun rememberTermuxPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return { launcher.launch(TERMUX_RUN_COMMAND) }
}

/** Opens Termux, which installs its base system the first time. False when it is not installed. */
fun Context.openTermux(): Boolean {
    val launch = packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE) ?: return false
    return runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

/** This app's system settings page, where the permission can be granted when the dialog no longer appears. */
fun Context.openAppSettings() {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}
