package io.github.mirageyep.personalagent.data.background

import android.app.ServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.schedule.BackgroundWork
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What needs [ReplyService] right now: the [chats] with a reply at work, and work of scheduled [tasks]. */
data class Needed(val chats: Set<String> = emptySet(), val tasks: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = chats.isEmpty() && tasks.isEmpty()
}

/**
 * Keeps replies going after the user leaves Cupcake (DEC-023), and scheduled tasks that start without it (DEC-029):
 * Android 16 cuts the network of an app that is not on screen within seconds, unless it has a foreground service.
 * [ReplyService] runs only while something needs it and no screen of Cupcake shows, so its notification never appears
 * while Cupcake is in use.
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
) : BackgroundWork {
    var needed = Needed()
        private set

    private var service: ReplyService? = null

    /**
     * The calls of [keep] that go on, each under a name of its own. A task that asks again right after a refusal would
     * change nothing under the old name, and nobody would start the service for it.
     */
    private val tasks = MutableStateFlow<Set<String>>(emptySet())

    private val calls = AtomicInteger()

    private enum class Start { NONE, UP, REFUSED }

    /** What became of the newest start of the service. */
    private val start = MutableStateFlow(Start.NONE)

    /** Runs as long as the app does. */
    suspend fun watch() = withContext(Dispatchers.Main.immediate) {
        combine(coordinator.working, tasks, visibility.visible) { chats, tasks, visible ->
            if (visible) Needed() else Needed(chats, tasks)
        }
            .distinctUntilChanged()
            .flowOn(dispatcher)
            .collect(::update)
    }

    override suspend fun keep(id: String, block: suspend () -> Unit): Boolean {
        // An older refusal says nothing about this start: an exact alarm may start the service, most others may not.
        start.compareAndSet(Start.REFUSED, Start.NONE)
        val call = "$id#${calls.incrementAndGet()}"
        tasks.update { it + call }
        try {
            val kept =
                withTimeoutOrNull(START_MS) {
                    combine(visibility.visible, start) { visible, start -> if (visible) Start.UP else start }
                        .first { it != Start.NONE }
                }
            if (kept != Start.UP) return false
            block()
            return true
        } finally {
            tasks.update { it - call }
        }
    }

    private fun update(now: Needed) {
        needed = now
        val running = service
        when {
            now.isEmpty -> {
                service = null
                start.value = Start.NONE
                running?.finish()
            }

            running != null -> running.show(now)

            else -> start()
        }
    }

    private fun start() {
        try {
            context.startForegroundService(Intent(context, ReplyService::class.java))
        } catch (e: ServiceStartNotAllowedException) {
            // Android allows this after an exact alarm, and just after a screen of Cupcake or one of its notification
            // buttons was used. Otherwise a task does not run, and a reply goes on for as long as Android lets it.
            start.value = Start.REFUSED
        }
    }

    /** [started] shows its notification. What needed it may have ended while Android started it. */
    fun onStarted(started: ReplyService) {
        service = started
        start.value = Start.UP
        if (needed.isEmpty) update(needed)
    }

    /** Android did not let the service show itself: today's time for it is used up. */
    fun onRefused() {
        start.value = Start.REFUSED
    }

    fun onEnded(ended: ReplyService) {
        if (service !== ended) return
        service = null
        start.value = Start.NONE
    }

    private companion object {
        /** An alarm may start the service for about 10 seconds. */
        const val START_MS = 8_000L
    }
}
