package io.github.mirageyep.personalagent.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Slot
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import io.github.mirageyep.personalagent.domain.threads.activeAt
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.feature.chat.ReplyBlock
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.feature.chat.toolBlocks
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where a terminal chat stands. */
enum class TaskState {
    /** The model is writing or a command runs. */
    RUNNING,

    /** A command waits for the user's approval. */
    WAITING,
    DONE,

    /** Stopped, interrupted or paused at the step limit: Continue goes on. */
    STOPPED,
    FAILED,

    /** Terminal mode is on, but nothing has run yet. */
    IDLE
}

data class TaskUi(
    val id: String,
    /** Null when the chat has no title yet. */
    val title: String?,
    val folder: String,
    val state: TaskState,
    /** Every tool call in the chat. */
    val steps: Int,
    /** The latest calls, oldest first. */
    val recent: List<ToolUi>,
    val activeAt: Long,
    /** Terminal mode is on; other chats are listed only while a call waits or runs. */
    val terminal: Boolean = true,
    /** For such a chat: the tool that waits or runs. */
    val activeTool: String? = null
)

/** A scheduled task on the Tasks page. */
data class ScheduledUi(
    val id: String,
    val name: String,
    /** Null for a schedule that this version cannot read. */
    val recurrence: Recurrence?,
    /** Paused by the user, after failures, or because its schedule cannot be read. */
    val paused: Boolean = false,
    val running: Boolean = false,
    /** When it runs next or tries again; null while it is paused. */
    val next: Long? = null,
    val zoneId: String,
    /** How the last run ended, when it did not go well. */
    val problem: TaskResult? = null,
    /** The chat of its last run, as long as there is one. */
    val chatId: String? = null,
    /** Its prompt, when that chat is the journal. */
    val messageId: String? = null
)

/** A reminder on the Tasks page: upcoming, or missed while notifications were off. */
data class ReminderRowUi(
    val id: String,
    val text: String,
    val dueAt: Long,
    val zoneId: String,
    val missed: Boolean,
    val conversationId: String?,
    val repeat: Recurrence? = null
)

data class TasksUiState(
    val loading: Boolean = true,
    val tasks: List<TaskUi> = emptyList(),
    val scheduled: List<ScheduledUi> = emptyList(),
    val reminders: List<ReminderRowUi> = emptyList(),
    val notificationsOn: Boolean = true,
    /** The user's, which times set by hand are meant in. */
    val zone: ZoneId = ZoneId.systemDefault()
) {
    /** No other reminder can be added. */
    val remindersFull: Boolean get() = reminders.count { !it.missed } >= Reminder.MAX_PENDING
}

/** Scheduled tasks, reminders, and the chats with terminal mode on with what they ran and whether they are done. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TasksViewModel
@Inject
constructor(
    conversations: ConversationRepository,
    settings: SettingsRepository,
    coordinator: GenerationCoordinator,
    reminderRows: ReminderRepository,
    private val reminders: RemindersManager,
    taskRows: TaskRepository,
    private val manager: TaskManager,
    profile: ProfileRepository,
    private val notifier: Notifier,
    private val clock: Clock
) : ViewModel() {
    private val threads: Flow<List<Pair<Conversation, List<Message>>>> =
        combine(
            conversations.observeConversations(archived = false),
            coordinator.toolActivity.map { it.keys }.distinctUntilChanged()
        ) { all, active ->
            // Other chats only while something needs the user or runs, so nothing that waits is hidden.
            all.filter { it.toolsEnabled || it.id in active }.sortedByDescending { it.activeAt }.take(MAX_TASKS)
        }
            .distinctUntilChanged()
            .flatMapLatest { list ->
                if (list.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(list.map { c -> conversations.observeMessages(c.id).map { c to it } }) { it.toList() }
                }
            }

    private val notificationsOn = MutableStateFlow(notifier.canNotify())

    private val zone: Flow<ZoneId> = profile.profile.map { PromptBuilder.zone(it) }.distinctUntilChanged()

    /** Which of the chats that tasks made last still exist. */
    private val lastChats: Flow<Set<String>> =
        taskRows.observeTasks().map { list -> list.mapNotNull { it.run.lastChatId }.toSet() }
            .distinctUntilChanged()
            .flatMapLatest { ids ->
                if (ids.isEmpty()) {
                    flowOf(emptySet())
                } else {
                    combine(ids.map { conversations.observeConversation(it) }) { found ->
                        found.mapNotNull { it?.id }.toSet()
                    }
                }
            }
            .distinctUntilChanged()

    private val scheduled: Flow<List<ScheduledUi>> =
        combine(taskRows.observeTasks(), manager.running, lastChats, zone) { list, running, chats, zone ->
            list.map { row(it, it.id in running, chats, Instant.ofEpochMilli(clock.now()), zone) }
        }

    private val reminderList =
        reminderRows.observeReminders(setOf(ReminderStatus.PENDING, ReminderStatus.MISSED)).map { list ->
            list.map {
                ReminderRowUi(
                    it.id,
                    it.text,
                    it.dueAt,
                    it.zoneId,
                    it.status == ReminderStatus.MISSED,
                    it.sourceConversationId,
                    it.recurrence
                )
            }
        }

    val state: StateFlow<TasksUiState> =
        combine(threads, coordinator.live, coordinator.toolActivity, settings.settings) { list, live, activity, s ->
            list.map { (c, messages) -> summarize(c, messages, live[c.id], activity[c.id], s.termuxWorkspace) }
        }.let { chats ->
            combine(chats, scheduled, reminderList, notificationsOn, zone) { tasks, planned, rows, on, zone ->
                TasksUiState(loading = false, tasks, planned, rows, on, zone)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksUiState())

    /** Opens its chat, so that the user can watch. */
    fun runNow(id: String, onChat: (String) -> Unit) = viewModelScope.launch { manager.runNow(id)?.let(onChat) }

    fun setEnabled(id: String, on: Boolean) = viewModelScope.launch { manager.setEnabled(id, on) }

    fun deleteTask(id: String) = viewModelScope.launch { manager.delete(id) }

    /** Adds one without [id], and changes the one with it. [at] is its first time. */
    fun saveReminder(id: String?, text: String, at: Instant, repeat: Recurrence?) = viewModelScope.launch {
        val zone = zone.first()
        if (id == null) {
            reminders.create(text, at, zone, conversationId = null, messageId = null, repeat)
        } else {
            reminders.update(id, text, at, zone, repeat)
        }
    }

    fun cancelReminder(id: String) = viewModelScope.launch { reminders.cancel(id) }

    fun dismissReminder(id: String) = viewModelScope.launch { reminders.dismiss(id) }

    /** After notifications were asked for, and when the page shows. */
    fun refreshNotifications() {
        notificationsOn.value = notifier.canNotify()
    }

    companion object {
        const val MAX_TASKS = 30
        private const val RECENT = 4

        /** One scheduled task. [lastChats] are the chats of last runs that still exist. */
        fun row(
            task: ScheduledTask,
            running: Boolean,
            lastChats: Set<String>,
            now: Instant,
            zone: ZoneId
        ): ScheduledUi {
            val run = task.run
            val recurrence = task.recurrence
            val next =
                when {
                    !task.enabled || recurrence == null -> null

                    run.retryAt != null -> Instant.ofEpochMilli(run.retryAt)

                    else ->
                        // It is in the future when the clock was set back.
                        when (
                            val slot = recurrence.slot(
                                minOf(Instant.ofEpochMilli(run.since), now),
                                run.lastDay,
                                now,
                                zone
                            )
                        ) {
                            is Slot.Wait -> slot.at
                            is Slot.Due -> slot.at
                            is Slot.Missed -> slot.next
                        }
                }
            return ScheduledUi(
                id = task.id,
                name = task.name,
                recurrence = recurrence,
                paused = !task.enabled || recurrence == null,
                running = running,
                next = next?.toEpochMilli(),
                zoneId = zone.id,
                problem = run.lastResult?.takeIf { it in PROBLEMS && !running },
                chatId = run.lastChatId?.takeIf { it in lastChats },
                messageId = run.lastMessageId
            )
        }

        private val PROBLEMS = setOf(TaskResult.FAILED, TaskResult.SKIPPED, TaskResult.REFUSED)

        /** One chat as a task. [live] is its reply while it streams; [activity] its waiting or running call. */
        fun summarize(
            conversation: Conversation,
            messages: List<Message>,
            live: Message?,
            activity: ToolActivity?,
            root: String
        ): TaskUi {
            val path =
                ThreadPath.compute(messages, conversation.activeLeafId).map { saved ->
                    // The database lags behind the stream; once it has the final version, it wins.
                    val stale = saved.status == MessageStatus.STREAMING || saved.status == MessageStatus.PENDING
                    if (stale && live?.id == saved.id) live else saved
                }
            val tools =
                path.filter { it.role == MessageRole.ASSISTANT }.flatMap { m ->
                    m.toolBlocks(activity?.takeIf { it.messageId == m.id })
                        .filterIsInstance<ReplyBlock.Tool>()
                        .map { it.tool }
                }
            val last = path.lastOrNull { it.role == MessageRole.ASSISTANT }
            val state =
                when {
                    activity?.state == ToolActivity.State.WAITING || tools.any { it.state == ToolState.WAITING } ->
                        TaskState.WAITING

                    last == null -> TaskState.IDLE

                    last.status == MessageStatus.STREAMING || last.status == MessageStatus.PENDING ->
                        TaskState.RUNNING

                    last.status == MessageStatus.ERROR -> TaskState.FAILED

                    last.status == MessageStatus.CANCELLED || last.status == MessageStatus.INTERRUPTED ||
                        GenerationCoordinator.canContinue(last) -> TaskState.STOPPED

                    tools.isEmpty() -> TaskState.IDLE

                    else -> TaskState.DONE
                }
            return TaskUi(
                id = conversation.id,
                title = conversation.title?.takeIf { it.isNotBlank() },
                folder = Workspace(root, conversation.workspaceDir).display,
                state = state,
                steps = tools.size,
                recent = tools.takeLast(RECENT),
                activeAt = conversation.activeAt,
                terminal = conversation.toolsEnabled,
                activeTool = activity?.toolName
            )
        }
    }
}
