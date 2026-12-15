package io.github.mirageyep.personalagent.domain.chat

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Opens when the startup tasks have run. Continuing an old reply waits for it, so marking replies of the previous
 * process as interrupted cannot hit one that runs again.
 */
@Singleton
class StartupGate @Inject constructor() {
    private val done = CompletableDeferred<Unit>()

    fun open() {
        done.complete(Unit)
    }

    suspend fun await() {
        withTimeoutOrNull(WAIT_MS) { done.await() }
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
