package io.github.mirageyep.personalagent.core.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/** Hardware keyboard shortcuts (PLAN §6.6). */
enum class KeyShortcut {
    NewThread,
    SwitchModel,
    Stop;

    companion object {
        fun of(event: KeyEvent): KeyShortcut? = when {
            event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0 -> null
            event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers() -> Stop
            !event.hasModifiers(KeyEvent.META_CTRL_ON) -> null
            event.keyCode == KeyEvent.KEYCODE_N -> NewThread
            event.keyCode == KeyEvent.KEYCODE_K -> SwitchModel
            else -> null
        }
    }
}

/**
 * Screens register what a shortcut does while they are shown; the newest one wins. The activity feeds this, because
 * Compose only sees keys while something in it has the focus.
 */
class KeyShortcuts {
    private class Handler(val shortcut: KeyShortcut, val action: () -> Unit)

    private val handlers = mutableListOf<Handler>()

    /** Returns a function that removes the handler again. */
    fun register(shortcut: KeyShortcut, action: () -> Unit): () -> Unit {
        val handler = Handler(shortcut, action)
        handlers += handler
        return { handlers -= handler }
    }

    /** True when something reacted. */
    fun dispatch(shortcut: KeyShortcut): Boolean {
        val handler = handlers.lastOrNull { it.shortcut == shortcut } ?: return false
        handler.action()
        return true
    }
}

val LocalKeyShortcuts = staticCompositionLocalOf { KeyShortcuts() }

@Composable
fun OnKeyShortcut(shortcut: KeyShortcut, enabled: Boolean = true, action: () -> Unit) {
    val shortcuts = LocalKeyShortcuts.current
    val current by rememberUpdatedState(action)
    if (!enabled) return
    DisposableEffect(shortcuts, shortcut) {
        val remove = shortcuts.register(shortcut) { current() }
        onDispose { remove() }
    }
}
