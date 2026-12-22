package io.github.mirageyep.personalagent.data.background

import android.app.ServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Keeps replies going after the user leaves Cupcake (DEC-023): Android 16 cuts the network of an app that is not on
 * screen within seconds, unless it has a foreground service. [ReplyService] runs only while a reply is at work and no
 * screen of Cupcake shows, so its notification never appears while Cupcake is in use.
 *
 * Only this class starts and ends the service, on the main thread, so a quick leave and return cannot leave a reply
 * without it.
 */
@Singleton
class BackgroundReplies
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val coordinator: GenerationCoordinator,
    private val visibility: AppVisibility,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) {
    /** The chats that need the service right now. */
    var chats: Set<String> = emptySet()
        private set

    private var service: ReplyService? = null

    /** Runs as long as the app does. */
    suspend fun watch() = withContext(Dispatchers.Main.immediate) {
        combine(coordinator.working, visibility.visible) { working, visible -> if (visible) emptySet() else working }
            .distinctUntilChanged()
            .flowOn(dispatcher)
            .collect(::update)
    }

    private fun update(needed: Set<String>) {
        chats = needed
        val running = service
        when {
            needed.isEmpty() -> {
                service = null
                running?.finish()
            }

            running != null -> running.show(needed)

            else -> start()
        }
    }

    private fun start() {
        try {
            context.startForegroundService(Intent(context, ReplyService::class.java))
        } catch (e: ServiceStartNotAllowedException) {
            // Android allows this just after a screen of Cupcake or one of its notification buttons was used, which is
            // when it is needed. Otherwise the reply goes on for as long as Android lets it.
        }
    }

    /** [started] shows its notification. The reply may have ended while Android started it. */
    fun onStarted(started: ReplyService) {
        service = started
        if (chats.isEmpty()) update(chats)
    }

    fun onEnded(ended: ReplyService) {
        if (service === ended) service = null
    }
}
