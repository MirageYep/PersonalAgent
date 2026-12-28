package io.github.mirageyep.personalagent.core.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Android's page for voices. It has no documented name, so there are two others to fall back on. */
fun Context.openVoiceSettings() {
    listOf("com.android.settings.TTS_SETTINGS", "android.speech.tts.engine.INSTALL_TTS_DATA", Settings.ACTION_SETTINGS)
        .firstOrNull { action ->
            runCatching { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
}
