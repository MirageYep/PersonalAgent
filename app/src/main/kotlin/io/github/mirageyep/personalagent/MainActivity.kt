package io.github.mirageyep.personalagent

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.navigation.CupcakeApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** A `personalagent://import` link waiting to be shown on the import confirmation screen. */
    private var pendingImport by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            CupcakeTheme {
                CupcakeApp(pendingImport = pendingImport, onImportConsumed = { pendingImport = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme.equals(TransferCodec.SCHEME, ignoreCase = true)) {
            // Over-long links are passed through; the import screen reports them as too large.
            pendingImport = data.toString().take(MAX_LINK_CHARS)
        }
    }

    private companion object {
        /** base64 of 64 KB plus the prefix; anything longer cannot be a valid link. */
        const val MAX_LINK_CHARS = 96 * 1024
    }
}
