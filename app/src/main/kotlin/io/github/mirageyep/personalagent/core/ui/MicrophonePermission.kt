package io.github.mirageyep.personalagent.core.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** BLOCKED: Android does not ask any more; only the app's settings can change that. */
enum class MicrophoneAnswer { ALLOWED, DENIED, BLOCKED }

fun Context.mayUseMicrophone(): Boolean =
    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Returns a function that asks for the microphone, or answers at once if it is allowed already. */
@Composable
fun rememberMicrophoneRequest(onAnswer: (MicrophoneAnswer) -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            onAnswer(
                when {
                    granted -> MicrophoneAnswer.ALLOWED

                    activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true ->
                        MicrophoneAnswer.DENIED

                    else -> MicrophoneAnswer.BLOCKED
                }
            )
        }
    return {
        if (context.mayUseMicrophone()) {
            onAnswer(MicrophoneAnswer.ALLOWED)
        } else {
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
