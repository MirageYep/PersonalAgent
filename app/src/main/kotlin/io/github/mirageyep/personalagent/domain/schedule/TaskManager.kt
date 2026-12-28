package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.notify.TaskNotice
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.threads.Snippets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs scheduled tasks at their times (PLAN §9.5.2). What a run has been through is stored in its [TaskRun], and every
 * change happens under one lock, so no date runs twice, whatever alarms, restarts and changes of the clock do.
 *
 * Only an alarm starts a run: after an exact alarm Android allows the service that keeps the network, after a restart
 * it does not. So everything else here sets alarms.
 */
@Singleton
class TaskManager
@Inject
constructor(
    private val tasks: TaskRepository,
    private val alarms: AlarmScheduler,
    /** The chat core, which a reminder's alarm does not need. */
    private val runner: Provider<TaskRunner>,
    private val notifier: Notifier,
    private val conversations: ConversationRepository,
    private val profile: ProfileRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope
) : AlarmHandler {
    override val kind: String = KIND

    private val lock = Mutex()

    /** What is going on in this process, by task. */
    private val runs = HashMap<String, Run>()

    private val _running = MutableStateFlow<Set<String>>(emptySet())

    /** The tasks with a run that is going on. */
    val running: StateFlow<Set<String>> = _running.asStateFlow()

    private class Run(val byHand: Boolean) {
        /** Completed when Android allowed or refused the network. */
        val up = CompletableDeferred<Unit>()

        /** Completed with null when the run ends without a chat. */
        val chat = CompletableDeferred<String?>()

        /** The task was changed or paused since. The run goes on, but no longer decides when the next one comes. */
        var detached = false

        lateinit var job: Job

        /** It is the run of a date in the schedule. */
        val scheduled: Boolean get() = !byHand && !detached
    }

    private suspend fun <T> locked(block: suspend () -> T): T = withContext(NonCancellable) {
        lock.withLock { block() }
    }

    private fun key(id: String) = AlarmKey(KIND, id)

    private suspend fun zone() = PromptBuilder.zone(profile.profile.first())

    /** Adds or changes a task, which counts from now on. False when there are too many. */
    suspend fun save(task: ScheduledTask): Boolean = locked {
        val old = tasks.getTask(task.id)
        if (old == null && tasks.observeTasks().first().size >= ScheduledTask.MAX_TASKS) return@locked false
        val now = clock.now()
        val state = fresh(old?.run ?: TaskRun(), now)
        // With new times it may run again on a day it already ran on.
        val run = if (old?.schedule == task.schedule) state else state.copy(lastDay = null)
        restart(task.copy(createdAt = old?.createdAt ?: now, updatedAt = now, run = run), now)
        true
    }

    /** Pauses or resumes a task. The run that is going on ends as usual. */
    suspend fun setEnabled(id: String, on: Boolean) = locked {
        val task = tasks.getTask(id)?.takeIf { it.enabled != on } ?: return@locked
        val now = clock.now()
        restart(task.copy(enabled = on, updatedAt = now, run = fresh(task.run, now)), now)
    }

    /** Times that have passed, attempts that wait and earlier failures no longer count. */
    private fun fresh(state: TaskRun, now: Long) = state.copy(since = now, attempt = 0, retryAt = null, failures = 0)

    private suspend fun restart(task: ScheduledTask, now: Long) {
        runs[task.id]?.detached = true
        tasks.saveTask(task)
        plan(task, now, zone())
    }

    /** Deletes a task and stops its run. Its chats stay. */
    suspend fun delete(id: String) {
        val run =
            locked {
                tasks.deleteTask(id)
                alarms.cancel(key(id))
                forget(id)?.also { it.job.cancel() }
            }
        run?.job?.join()
    }

    /** Runs a task at once, also a paused one. Its new chat, or null when it is running already or could not start. */
    suspend fun runNow(id: String): String? {
        val run =
            locked {
                if (id in runs) return@locked null
                tasks.getTask(id)?.let { start(it, chatId = null, byHand = true) }
            }
        return run?.chat?.await()
    }

    override suspend fun onAlarm(id: String) {
        val run = locked { wake(id) } ?: return
        // Android keeps the phone awake as long as its alarm is being handled.
        withTimeoutOrNull(START_MS) { run.up.await() }
    }

    override suspend fun rescheduleAll() = locked {
        val now = clock.now()
        val zone = zone()
        tasks.observeTasks().first().forEach { plan(it, now, zone) }
    }

    /** Before "Delete everything" empties the table. Runs that are going on are stopped. */
    override suspend fun cancelAll() {
        val stopped =
            locked {
                tasks.observeTasks().first().forEach { alarms.cancel(key(it.id)) }
                runs.keys.toList().mapNotNull(::forget).onEach { it.job.cancel() }
            }
        stopped.forEach { it.job.join() }
    }

    /** Sets the alarm for what comes next, and keeps a date that is too late as skipped. Never starts a run. */
    private suspend fun plan(task: ScheduledTask, now: Long, zone: ZoneId) {
        val recurrence = task.recurrence
        if (!task.enabled || recurrence == null) return alarms.cancel(key(task.id))
        // It is in the future when the clock was set back.
        var state = task.run.copy(since = minOf(task.run.since, now))
        val waiting = state.retryAt
        val at =
            if (waiting != null) {
                waiting.coerceIn(now + SOON_MS, now + ATTEMPTS_AFTER_MS.last())
            } else {
                when (val slot = recurrence.slot(state.since.instant(), state.lastDay, now.instant(), zone)) {
                    is Slot.Wait -> slot.at.toEpochMilli()

                    is Slot.Due -> now + SOON_MS

                    is Slot.Missed -> {
                        state = state.copy(since = now, lastAt = now, lastResult = TaskResult.SKIPPED)
                        slot.next.toEpochMilli()
                    }
                }
            }
        if (state != task.run) tasks.saveTask(task.copy(run = state))
        alarms.schedule(key(task.id), at)
    }

    /** What an alarm brings: the first or another attempt of a run, which is returned, or only the next alarm. */
    private suspend fun wake(id: String): Run? {
        val task = tasks.getTask(id) ?: return null
        val now = clock.now()
        val zone = zone()
        val state = task.run
        val day = state.lastDay
        val going = runs[id]
        val recurrence = task.recurrence
        when {
            !task.enabled || recurrence == null -> plan(task, now, zone)

            // The next alarm looks again. It only matters when the process has died by then.
            going != null -> {
                val at = now + LEASE_MS
                if (going.scheduled) tasks.saveTask(task.copy(run = state.copy(retryAt = at)))
                alarms.schedule(key(id), at)
            }

            state.retryAt == null -> {
                val slot = recurrence.slot(state.since.instant(), day, now.instant(), zone)
                if (slot is Slot.Due) return claim(task, slot.day, attempt = 1, now)
                plan(task, now, zone)
            }

            // The clock was set back since the alarm was scheduled.
            state.retryAt - now > EARLY_MS -> plan(task, now, zone)

            day != null && state.attempt <= MAX_ATTEMPTS && now.instant() <= recurrence.latest(day, zone) ->
                return claim(task, day, state.attempt, now)

            else -> settle(task, Run(byHand = false), RunEnd(TaskResult.REFUSED), now, zone)
        }
        return null
    }

    /**
     * Starts an attempt after it was written down. Its alarm is a lease: a run that is still going on then renews it,
     * and when Android has killed the process meanwhile, it brings the next attempt.
     */
    private suspend fun claim(task: ScheduledTask, day: LocalDate, attempt: Int, now: Long): Run {
        val lease = now + LEASE_MS
        val claimed =
            task.copy(
                run = TaskRun(
                    since = now,
                    attempt = attempt + 1,
                    retryAt = lease,
                    lastDay = day,
                    failures = task.run.failures,
                    lastChatId = task.run.lastChatId.takeIf { attempt > 1 },
                    lastMessageId = task.run.lastMessageId.takeIf { attempt > 1 }
                )
            )
        tasks.saveTask(claimed)
        alarms.schedule(key(task.id), lease)
        return start(claimed, claimed.run.lastChatId, byHand = false)
    }

    private fun start(task: ScheduledTask, chatId: String?, byHand: Boolean): Run {
        val run = Run(byHand)
        runs[task.id] = run
        _running.value = runs.keys.toSet()
        run.job =
            scope.launch {
                try {
                    runner.get().run(
                        task,
                        chatId,
                        byHand,
                        Progress(task.id, run),
                        promptId = task.run.lastMessageId.takeIf { chatId != null }
                    )
                } finally {
                    run.up.complete(Unit)
                    run.chat.complete(null)
                }
            }
        return run
    }

    /** Null when nothing is going on. */
    private fun forget(id: String): Run? = runs.remove(id)?.also { _running.value = runs.keys.toSet() }

    private inner class Progress(private val taskId: String, private val run: Run) : TaskRunner.Events {
        override fun up() {
            run.up.complete(Unit)
        }

        override fun opens(chatId: String) {
            run.chat.complete(chatId)
        }

        override suspend fun sent(chatId: String, promptId: String) {
            // From now on another attempt goes on there.
            locked {
                if (runs[taskId] === run && run.scheduled) {
                    tasks.getTask(taskId)?.let {
                        tasks.saveTask(it.copy(run = it.run.copy(lastChatId = chatId, lastMessageId = promptId)))
                    }
                }
            }
        }

        override suspend fun ended(end: RunEnd) = locked {
            // Not when its task, or everything, was deleted meanwhile.
            if (runs[taskId] !== run) return@locked
            forget(taskId)
            val task = tasks.getTask(taskId) ?: return@locked
            val now = clock.now()
            val zone = zone()
            val next = if (run.scheduled && end.again) nextAttempt(task, now, zone) else null
            if (next == null) return@locked settle(task, run, end, now, zone)
            tasks.saveTask(task.copy(run = task.run.copy(retryAt = next)))
            alarms.schedule(key(taskId), next)
        }
    }

    /** Null when there were enough attempts, or it would be too late. */
    private fun nextAttempt(task: ScheduledTask, now: Long, zone: ZoneId): Long? {
        val day = task.run.lastDay ?: return null
        val at = now + (ATTEMPTS_AFTER_MS.getOrNull(task.run.attempt - 2) ?: return null)
        return at.takeIf { it.instant() <= (task.recurrence ?: return null).latest(day, zone) }
    }

    /** Keeps what became of a run, tells the user and plans the next one. */
    private suspend fun settle(task: ScheduledTask, run: Run, ended: RunEnd, now: Long, zone: ZoneId) {
        val state = task.run
        // Android refused the last attempt, but an earlier one had started.
        val end =
            if (ended.result == TaskResult.REFUSED && !run.byHand && state.lastChatId != null) {
                RunEnd(TaskResult.FAILED, state.lastChatId, messageId = state.lastMessageId)
            } else {
                ended
            }
        val done = end.result == TaskResult.DONE
        var after = task
        // A date that waits for another attempt is settled by a good run by hand, and left alone by any other.
        if (!run.byHand || state.retryAt == null || done) {
            val failures =
                when {
                    done -> 0
                    end.result == TaskResult.FAILED && run.scheduled -> state.failures + 1
                    else -> state.failures
                }
            after =
                task.copy(
                    enabled = task.enabled && failures < MAX_FAILURES,
                    run = TaskRun(
                        since = state.since,
                        lastDay = state.lastDay,
                        failures = failures,
                        lastAt = now,
                        lastResult = end.result,
                        lastChatId = end.chatId,
                        lastCostUsd = end.costUsd,
                        lastMessageId = end.messageId
                    )
                )
            tasks.saveTask(after)
        }
        if (done && end.chatId != null) conversations.archiveUnanswered(task.id, keep = end.chatId)
        if (end.result != TaskResult.STOPPED && end.result != TaskResult.SKIPPED) {
            notifier.showTask(
                TaskNotice(
                    taskId = task.id,
                    name = task.name,
                    chatId = end.chatId,
                    messageId = end.messageId,
                    text = end.text?.let(::excerpt),
                    failed = !done,
                    paused = task.enabled && !after.enabled,
                    byHand = run.byHand,
                    silent = now.instant().atZone(zone).toLocalTime() in settings.settings.first().quietHours
                )
            )
        }
        plan(after, now, zone)
    }

    private fun excerpt(text: String): String {
        val plain = Snippets.plain(text)
        return if (plain.length <= EXCERPT_CHARS) plain else plain.take(EXCERPT_CHARS).trimEnd() + "…"
    }

    private fun Long.instant() = Instant.ofEpochMilli(this)

    companion object {
        const val KIND = "task"

        /** How long after one attempt the next one comes. */
        val ATTEMPTS_AFTER_MS = listOf(10 * 60_000L, 30 * 60_000L, 60 * 60_000L)

        /** With the first one. */
        private val MAX_ATTEMPTS = ATTEMPTS_AFTER_MS.size + 1

        /** Runs that fail in a row until the task is paused. */
        const val MAX_FAILURES = 3

        const val LEASE_MS = 30 * 60_000L

        /** For a run that is due now, so that an alarm can start it. */
        const val SOON_MS = 30_000L

        /** An alarm this early means the clock moved back: it is scheduled again. */
        private const val EARLY_MS = 60_000L

        /** `goAsync()` allows about 10 seconds. */
        private const val START_MS = 8_000L

        private const val EXCERPT_CHARS = 300
    }
}
