package io.github.mirageyep.personalagent.domain.today

import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Where the card on Home and the widget get the day from (PLAN §9.6.5). */
class DayLists
@Inject
constructor(
    reminders: ReminderRepository,
    tasks: TaskRepository,
    memories: MemoryRepository,
    profile: ProfileRepository
) {
    /** The day for any moment. Emits again when a reminder, a task, a memory or the time zone changes. */
    val at: Flow<(Instant) -> DayList> =
        combine(
            reminders.observeReminders(setOf(ReminderStatus.PENDING, ReminderStatus.MISSED, ReminderStatus.FIRED)),
            tasks.observeTasks(),
            memories.observeMemories(),
            profile.profile.map { PromptBuilder.zone(it) }.distinctUntilChanged()
        ) { due, runs, known, zone -> { now -> DayList.of(due, runs, known, now, zone) } }
}
