package io.github.mirageyep.personalagent.data.startup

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
    private val conversations: ConversationRepository
) {
    suspend fun run() {
        personas.ensureBuiltins()
        conversations.markInterrupted()
    }
}
