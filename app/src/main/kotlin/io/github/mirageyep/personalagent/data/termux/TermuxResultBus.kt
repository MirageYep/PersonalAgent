package io.github.mirageyep.personalagent.data.termux

import android.os.Bundle
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred

/** Request id → the result Termux will send. Results nobody waits for (the process restarted) are dropped. */
class TermuxResultBus {
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Bundle>>()

    fun register(id: String): CompletableDeferred<Bundle> = CompletableDeferred<Bundle>().also { waiting[id] = it }

    fun waiting(id: String): CompletableDeferred<Bundle>? = waiting[id]

    fun complete(id: String, result: Bundle) {
        waiting.remove(id)?.complete(result)
    }

    fun forget(id: String) {
        waiting.remove(id)
    }

    companion object {
        /** The receiver is created by the system, so it and the runner meet here. */
        val shared = TermuxResultBus()
    }
}
