package io.github.mirageyep.personalagent.data.tile

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Android's side of [ModelTile]: it draws the look and takes the taps. */
@AndroidEntryPoint
class ModelTileService : TileService() {
    @Inject lateinit var modelTile: ModelTile

    @Inject lateinit var refresher: TileRefresher

    /** For the taps: Android may end this service at any time. */
    @Inject @ApplicationScope
    lateinit var appScope: CoroutineScope

    private val scope = MainScope()
    private var listening: Job? = null

    override fun onTileAdded() = refresher.refresh()

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch { modelTile.look.collect(::show) }
    }

    override fun onStopListening() {
        listening?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    /** It decides who gets the next chat and what that costs, so a locked phone asks first. */
    override fun onClick() = if (isLocked && isSecure) unlockAndRun(::next) else next()

    private fun next() {
        appScope.launch {
            if (!modelTile.next()) withContext(Dispatchers.Main) { openModelBubble() }
        }
    }

    private fun show(look: TileLook) {
        val tile = qsTile ?: return
        val label = look.model ?: getString(R.string.tile_label)
        val subtitle = if (look.model == null) getString(R.string.model_chip_none) else look.provider
        tile.label = label
        tile.subtitle = subtitle
        tile.contentDescription = look.model?.let { getString(R.string.tile_cd, it) } ?: "$label, $subtitle"
        // No switch, so never on. "Unavailable" would take no taps.
        tile.state = Tile.STATE_INACTIVE
        tile.updateTile()
    }

    private fun openModelBubble() {
        val intent =
            Intent(AppIntents.ACTION_SWITCH_MODEL)
                .setComponent(packageManager.getLaunchIntentForPackage(packageName)?.component)
                .setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        TileServiceCompat.startActivityAndCollapse(
            this,
            PendingIntentActivityWrapper(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT, false)
        )
    }
}
