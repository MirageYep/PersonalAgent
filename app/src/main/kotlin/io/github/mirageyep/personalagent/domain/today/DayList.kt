package io.github.mirageyep.personalagent.domain.today

import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One line of [DayList]. */
sealed interface DayLine {
    data class Due(val text: String, val at: Long, val missed: Boolean) : DayLine

    /** How a scheduled task ended. Neither its prompt nor its answer. */
    data class Result(
        val name: String,
        val at: Long,
        val failed: Boolean,
        val chatId: String?,
        val messageId: String?
    ) : DayLine

    data class Goal(val text: String) : DayLine
}

/** What today holds, for the card on Home (PLAN §9.5.3). Made on the phone from what is there. */
data class DayList(
    val day: LocalDate,
    val zone: ZoneId,
    val lines: List<DayLine>,
    /** Reminders of today that have no line. */
    val more: Int = 0,
    /**
     * Everything that is true of today, for a text that was written earlier: also what has no line now, reminders that
     * have come, and what a missed one was before.
     */
    val holds: List<DayLine> = emptyList(),
    /** When it is no longer right: the next reminder comes, or the day ends. */
    val until: Long
) {
    /** Worth a few sentences: more than one thing, and not just a goal. */
    val isRich: Boolean get() = lines.size > 1 && lines.any { it !is DayLine.Goal }

    companion object {
        const val MAX_REMINDERS = 3
        const val MAX_RESULTS = 2
        private val SHOWN = setOf(TaskResult.DONE, TaskResult.FAILED, TaskResult.REFUSED)

        fun of(
            reminders: List<Reminder>,
            tasks: List<ScheduledTask>,
            memories: List<Memory>,
            now: Instant,
            zone: ZoneId
        ): DayList {
            val day = now.atZone(zone).toLocalDate()
            val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val ofToday = reminders.filter { it.dueAt in from until end }.sortedBy { it.dueAt }
            val missed = ofToday.filter { it.status == ReminderStatus.MISSED }
            val coming = ofToday.filter { it.status == ReminderStatus.PENDING && it.dueAt > now.toEpochMilli() }
            val due = (missed + coming).map { DayLine.Due(it.text, it.dueAt, it.status == ReminderStatus.MISSED) }
            val came =
                reminders.filter { (it.firedAt ?: 0) in from until end && it.status != ReminderStatus.CANCELLED }.map {
                    // One that repeats has already moved on to its next date.
                    val at = it.recurrence?.takeIf { r -> r.isOn(day) }?.time?.let { t -> day.atTime(t).atZone(zone) }
                    DayLine.Due(it.text, at?.toInstant()?.toEpochMilli() ?: it.dueAt, missed = false)
                }
            val about = ofToday.filter { it.status == ReminderStatus.MISSED || it.status == ReminderStatus.PENDING }
            val results =
                tasks.filter { (it.run.lastAt ?: 0) in from until end && it.run.lastResult in SHOWN }
                    .sortedByDescending { it.run.lastAt }
                    .map {
                        DayLine.Result(
                            it.name,
                            checkNotNull(it.run.lastAt),
                            failed = it.run.lastResult != TaskResult.DONE,
                            it.run.lastChatId,
                            it.run.lastMessageId
                        )
                    }
            val goals =
                memories.filter { it.type == MemoryType.GOAL && it.status == MemoryStatus.ACTIVE && !it.sensitive }
                    .sortedWith(compareBy({ it.createdAt }, { it.id }))
            val goal =
                if (goals.isEmpty()) null else goals[Math.floorMod(day.toEpochDay(), goals.size.toLong()).toInt()]
            return DayList(
                day,
                zone,
                due.take(MAX_REMINDERS) + results.take(MAX_RESULTS) +
                    listOfNotNull(goal?.let { DayLine.Goal(it.content) }),
                more = (due.size - MAX_REMINDERS).coerceAtLeast(0),
                holds =
                    due + came + about.map { DayLine.Due(it.text, it.dueAt, missed = false) } + results +
                        goals.map { DayLine.Goal(it.content) },
                until = coming.firstOrNull()?.dueAt ?: end
            )
        }
    }
}
