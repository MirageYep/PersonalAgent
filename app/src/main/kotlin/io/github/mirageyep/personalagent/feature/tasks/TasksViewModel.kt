package io.github.mirageyep.personalagent.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.threads.activeAt
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.feature.chat.ReplyBlock
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.feature.chat.toolBlocks
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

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
    val activeAt: Long
)

data class TasksUiState(val loading: Boolean = true, val tasks: List<TaskUi> = emptyList())

/** The chats with terminal mode on, newest first, with what they ran and whether they are done. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TasksViewModel
@Inject
constructor(
    conversations: ConversationRepository,
    settings: SettingsRepository,
    coordinator: GenerationCoordinator
) : ViewModel() {
    private val threads: Flow<List<Pair<Conversation, List<Message>>>> =
        conversations.observeConversations(archived = false)
            .map { all -> all.filter { it.toolsEnabled }.sortedByDescending { it.activeAt }.take(MAX_TASKS) }
            .distinctUntilChanged()
            .flatMapLatest { list ->
                if (list.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(list.map { c -> conversations.observeMessages(c.id).map { c to it } }) { it.toList() }
                }
            }

    val state: StateFlow<TasksUiState> =
        combine(threads, coordinator.live, coordinator.toolActivity, settings.settings) { list, live, activity, s ->
            TasksUiState(
                loading = false,
                tasks =
                    list.map { (c, messages) ->
                        summarize(c, messages, live[c.id], activity[c.id], s.termuxWorkspace)
                    }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksUiState())

    companion object {
        const val MAX_TASKS = 30
        private const val RECENT = 4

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
                activeAt = conversation.activeAt
            )
        }
    }
}
