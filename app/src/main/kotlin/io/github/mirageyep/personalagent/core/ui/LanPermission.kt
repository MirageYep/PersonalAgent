package io.github.mirageyep.personalagent.core.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/** Returns a function that asks for local network access (Android 17+) and reports whether it was granted. */
@Composable
fun rememberLanPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            onResult(true)
        }
    }
}
