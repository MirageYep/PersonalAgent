package io.github.mirageyep.personalagent

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.ui.AppLock
import io.github.mirageyep.personalagent.core.ui.HiddenInRecents
import io.github.mirageyep.personalagent.core.ui.KeyShortcut
import io.github.mirageyep.personalagent.core.ui.KeyShortcuts
import io.github.mirageyep.personalagent.core.ui.LocalKeyShortcuts
import io.github.mirageyep.personalagent.core.ui.SecureWindow
import io.github.mirageyep.personalagent.domain.model.ThemeMode
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.navigation.AppViewModel
import io.github.mirageyep.personalagent.navigation.CupcakeApp
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()
    private val shortcuts = KeyShortcuts()

    @Inject lateinit var lock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { viewModel.state.value == null || lock.state == AppLock.State.UNKNOWN }
        enableEdgeToEdge()
        if (savedInstanceState == null) viewModel.request = LaunchRequest.of(intent)
        setContent {
            val app = viewModel.state.collectAsStateWithLifecycle().value ?: return@setContent
            if (lock.state == AppLock.State.UNKNOWN) return@setContent
            // The system remembers this, so the splash screen and the system bars match from the next start on.
            LaunchedEffect(app.themeMode) {
                getSystemService(UiModeManager::class.java).setApplicationNightMode(app.themeMode.nightMode())
            }
            SecureWindow(enabled = app.secureScreen)
            HiddenInRecents(enabled = app.appLock)
            CupcakeTheme(
                darkTheme =
                    when (app.themeMode) {
                        ThemeMode.SYSTEM -> isSystemInDarkTheme()
                        ThemeMode.LIGHT -> false
                        ThemeMode.DARK -> true
                    },
                dynamicColor = app.dynamicColor
            ) {
                CompositionLocalProvider(LocalKeyShortcuts provides shortcuts) {
                    CupcakeApp(
                        request = viewModel.request,
                        onRequestConsumed = { viewModel.request = null },
                        onboarding = app.fresh,
                        locked = lock.state == AppLock.State.LOCKED
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        LaunchRequest.of(intent)?.let { viewModel.request = it }
    }

    // Public in Activity; only androidx's own override is marked as restricted.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val shortcut = KeyShortcut.of(event)
        return (shortcut != null && shortcuts.dispatch(shortcut)) || super.dispatchKeyEvent(event)
    }

    /** The system's list of shortcuts (Meta + /). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data +=
            KeyboardShortcutGroup(
                getString(R.string.app_name),
                listOf(
                    KeyboardShortcutInfo(
                        getString(R.string.shortcut_new_thread),
                        KeyEvent.KEYCODE_N,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(
                        getString(R.string.shortcut_switch_model),
                        KeyEvent.KEYCODE_K,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(getString(R.string.composer_stop), KeyEvent.KEYCODE_ESCAPE, 0)
                )
            )
    }

    private fun ThemeMode.nightMode() = when (this) {
        ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
        ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
    }
}
