package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** How the last run of a task ended. REFUSED: Android did not let it start. Stored by name: never rename. */
enum class TaskResult { DONE, FAILED, SKIPPED, REFUSED, STOPPED }

/**
 * A prompt that Cupcake sends by itself at set times (PLAN §9.5.2), each time in a new chat. Null for persona, model
 * and effort means the default, as in a [ChatMode]. Backups store it as it is: never rename a field.
 */
@Serializable
data class ScheduledTask(
    val id: String,
    val name: String,
    val prompt: String,
    /** A [Recurrence] as text. */
    val schedule: String,
    val personaId: String? = null,
    /** The row id of a [ModelConfig]. */
    val modelRef: String? = null,
    val effort: ReasoningEffort? = null,
    /** Sends what the user wrote in the last 7 days along. */
    val withWeek: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
    /** Writes in the journal, while there is one, with the journal's persona and model (PLAN §9.5.3). */
    val inJournal: Boolean = false,
    /** Belongs to this phone, so it is not in backups. */
    @Transient val run: TaskRun = TaskRun()
) {
    /** Null for a schedule that this version cannot read. Then the task never runs and shows as paused. */
    val recurrence: Recurrence? get() = Recurrence.parse(schedule)?.takeIf { it !is Recurrence.Yearly }

    companion object {
        const val MAX_NAME_CHARS = 60
        const val MAX_PROMPT_CHARS = 4_000
        const val MAX_TASKS = 20

        /** The weekly reflection has a fixed id, so Settings finds it again whatever the user makes of it. */
        const val REFLECTION_ID = "builtin:reflection"
    }
}

/** Where a [ScheduledTask] stands. */
data class TaskRun(
    /** The last moment that was dealt with. Times of the schedule up to here never run. */
    val since: Long = 0,
    /**
     * The number of the next attempt of the run that has started, from 2; 0 between two runs. It counts on when an
     * attempt starts, so one that always ends with the process also comes to an end.
     */
    val attempt: Int = 0,
    /** When the next attempt starts, unless the one that is going on ends before. Null between two runs. */
    val retryAt: Long? = null,
    /** The date in the schedule of the newest run. It gets no second one. */
    val lastDay: LocalDate? = null,
    /** Runs that failed one after another. */
    val failures: Int = 0,
    /** When the newest run ended. This and what follows is empty from its start until then. */
    val lastAt: Long? = null,
    val lastResult: TaskResult? = null,
    /** The chat of the newest run, as soon as there is one; it may have been deleted. */
    val lastChatId: String? = null,
    /** Null when it is not known. */
    val lastCostUsd: Double? = null,
    /** Its prompt in [lastChatId], while it may need another attempt or when that chat is the journal. */
    val lastMessageId: String? = null
)
