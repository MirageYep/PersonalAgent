package io.github.mirageyep.personalagent.data.startup

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import javax.inject.Inject

/**
 * Idempotent work run once per process start: seed built-in personas and mark replies that were
 * streaming when the process died as interrupted (PLAN §4.5 process death).
 */
class StartupTasks
@Inject
constructor(
    private val personas: PersonaRepository,
    private val conversations: ConversationRepository,
    clock: Clock
) {
    /** Taken when the app object is created, before any screen can start a reply. */
    private val processStartedAt = clock.now()

    suspend fun run() {
        personas.ensureBuiltins()
        conversations.markInterrupted(createdBefore = processStartedAt)
    }
}
