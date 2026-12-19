package io.github.mirageyep.personalagent.data.startup

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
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
    private val attachments: AttachmentStore,
    private val gate: StartupGate,
    private val alarms: Set<@JvmSuppressWildcards AlarmHandler>,
    private val notifier: Notifier,
    clock: Clock
) {
    /** Taken when the app object is created, before any screen can start a reply. */
    private val processStartedAt = clock.now()

    suspend fun run() {
        personas.ensureBuiltins()
        conversations.markInterrupted(createdBefore = processStartedAt)
        // A fresh process has nothing waiting; old approval notifications would only mislead.
        notifier.cancelApprovals()
        gate.open()
        // Alarms come back here too after a force stop, which cancels them all.
        alarms.forEach { it.rescheduleAll() }
        // Images that were picked but never sent. The day of grace protects a draft being written right now.
        attachments.deleteUnused(conversations.attachmentPaths(), olderThan = processStartedAt - DAY_MS)
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1_000L
    }
}
