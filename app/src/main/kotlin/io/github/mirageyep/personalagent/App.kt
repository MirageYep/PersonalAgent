package io.github.mirageyep.personalagent

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.data.startup.StartupTasks
import io.github.mirageyep.personalagent.domain.notify.Notifier
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class App :
    Application(),
    Configuration.Provider {
    @Inject lateinit var startupTasks: StartupTasks

    @Inject lateinit var workerFactory: HiltWorkerFactory

    /** WorkManager starts on first use; its automatic start is removed in the manifest so it can create our workers. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    @Inject @ApplicationScope
    lateinit var appScope: CoroutineScope

    @Inject lateinit var notifier: Notifier

    override fun onCreate() {
        super.onCreate()
        // Before anything can post: an alarm may have started this process.
        notifier.createChannels()
        appScope.launch { startupTasks.run() }
    }
}
