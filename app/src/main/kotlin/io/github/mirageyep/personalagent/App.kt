package io.github.mirageyep.personalagent

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.data.startup.StartupTasks
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class App : Application() {
    @Inject lateinit var startupTasks: StartupTasks

    @Inject @ApplicationScope
    lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        appScope.launch { startupTasks.run() }
    }
}
