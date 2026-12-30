package io.github.mirageyep.personalagent.core.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/**
 * Asks to see the pictures on the phone; again when only some were allowed, which lets the user choose others.
 * [onAnswer] comes after every answer. When Android no longer asks, the app's settings open instead.
 */
@Composable
fun rememberPhotoPermissionRequest(onAnswer: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val answered = rememberUpdatedState(onAnswer)
    val asked = remember { mutableLongStateOf(0) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            // Nobody reads and answers a question that fast: Android refused by itself.
            val unasked = SystemClock.elapsedRealtime() - asked.longValue < UNASKED_MILLIS
            if (answers.values.none { it } && unasked) context.openAppSettings()
            answered.value()
        }
    return {
        asked.longValue = SystemClock.elapsedRealtime()
        launcher.launch(
            when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

                Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    arrayOf(Manifest.permission.READ_MEDIA_IMAGES)

                else ->
                    arrayOf(
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                    )
            }
        )
    }
}

private const val UNASKED_MILLIS = 400
