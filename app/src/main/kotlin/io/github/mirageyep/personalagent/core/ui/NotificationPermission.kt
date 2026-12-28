package io.github.mirageyep.personalagent.core.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/**
 * Asks for notifications (PLAN §9.3.6), only from a place that needs them: the system dialog while Android still shows
 * it, otherwise Cupcake's notification settings. [onResult] gets whether notifications are allowed now.
 *
 * With [settings] = false the settings stay closed, for a place where the user did something else than ask for them.
 */
@Composable
fun rememberNotificationPermissionRequest(settings: Boolean = true, onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnResult = rememberUpdatedState(onResult)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val activity = context.findActivity()
            // Denied for good: the dialog no longer appears, so the settings are the way.
            if (settings && !granted && activity != null &&
                !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                openNotificationSettings(context)
            }
            currentOnResult.value(granted)
        }
    return {
        val granted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        when {
            !granted -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            settings -> openNotificationSettings(context)
            else -> currentOnResult.value(true)
        }
    }
}

/** Cupcake's page in Android's notification settings (also where blocked channels are turned back on). */
fun openNotificationSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
