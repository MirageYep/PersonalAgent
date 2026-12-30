package io.github.mirageyep.personalagent

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration as AndroidConfiguration
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.data.background.BackgroundReplies
import io.github.mirageyep.personalagent.data.media.MediaThumbnailFetcher
import io.github.mirageyep.personalagent.data.search.MessageIndex
import io.github.mirageyep.personalagent.data.startup.StartupTasks
import io.github.mirageyep.personalagent.data.tile.ModelTile
import io.github.mirageyep.personalagent.data.widget.Widgets
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.notify.Notifier
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class App :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {
    @Inject lateinit var startupTasks: StartupTasks

    @Inject lateinit var workerFactory: HiltWorkerFactory

    /** WorkManager starts on first use; its automatic start is removed in the manifest so it can create our workers. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun newImageLoader(context: PlatformContext): ImageLoader = MediaThumbnailFetcher.loader(context)

    @Inject @ApplicationScope
    lateinit var appScope: CoroutineScope

    @Inject lateinit var notifier: Notifier

    @Inject lateinit var visibility: AppVisibility

    /** Created off the main thread: it brings the whole chat core with it. */
    @Inject lateinit var backgroundReplies: Lazy<BackgroundReplies>

    @Inject lateinit var modelTile: Lazy<ModelTile>

    @Inject lateinit var memoryVectors: Lazy<MemoryVectors>

    @Inject lateinit var messageIndex: Lazy<MessageIndex>

    @Inject lateinit var widgets: Lazy<Widgets>

    /** What the widgets were drawn with. */
    private lateinit var drawnWith: AndroidConfiguration

    override fun onCreate() {
        super.onCreate()
        drawnWith = AndroidConfiguration(resources.configuration)
        visibility.register(this)
        // Before anything can post: an alarm may have started this process.
        notifier.createChannels()
        appScope.launch { startupTasks.run() }
        appScope.launch { backgroundReplies.get().watch() }
        appScope.launch { modelTile.get().watch() }
        appScope.launch { memoryVectors.get().watch() }
        appScope.launch { messageIndex.get().watch() }
        appScope.launch { widgets.get().watch() }
    }

    override fun onConfigurationChanged(newConfig: AndroidConfiguration) {
        super.onConfigurationChanged(newConfig)
        val changed = drawnWith.diff(newConfig)
        drawnWith = AndroidConfiguration(newConfig)
        if (changed and (ActivityInfo.CONFIG_LOCALE or ActivityInfo.CONFIG_FONT_SCALE) != 0) {
            appScope.launch { widgets.get().draw() }
        }
    }
}
