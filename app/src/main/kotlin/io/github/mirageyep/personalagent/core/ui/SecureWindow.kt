package io.github.mirageyep.personalagent.core.ui

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import java.util.WeakHashMap

/** How many callers want each window kept private. Main thread only. */
private val holders = WeakHashMap<Window, Int>()

/**
 * Keeps the window out of screenshots, screen recordings and the recents thumbnail while this is composed and
 * [enabled]. The setting and the key editor can both ask for it: the flag goes when the last one leaves.
 */
@Composable
fun SecureWindow(enabled: Boolean = true) {
    val window = LocalActivity.current?.window ?: return
    if (!enabled) return
    DisposableEffect(window) {
        window.hold(1)
        onDispose { window.hold(-1) }
    }
}

/**
 * Keeps Cupcake's picture out of Recents while [enabled], and still allows screenshots. Android 12 can only do both or
 * neither.
 */
@Composable
fun HiddenInRecents(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        SecureWindow(enabled)
        return
    }
    val activity = LocalActivity.current ?: return
    LaunchedEffect(activity, enabled) { activity.setRecentsScreenshotEnabled(!enabled) }
}

private fun Window.hold(change: Int) {
    val count = (holders[this] ?: 0) + change
    holders[this] = count
    if (count > 0) {
        addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
