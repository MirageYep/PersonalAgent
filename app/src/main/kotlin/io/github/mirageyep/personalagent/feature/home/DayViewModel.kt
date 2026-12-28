package io.github.mirageyep.personalagent.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The card "My day" on Home (PLAN §9.5.3). */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel
@Inject
constructor(
    reminders: ReminderRepository,
    tasks: TaskRepository,
    memories: MemoryRepository,
    profile: ProfileRepository,
    private val settings: SettingsRepository,
    private val conversations: ConversationRepository,
    private val clock: Clock
) : ViewModel() {
    /** While Home shows, it is made anew when it is no longer right, and at least once a minute: a clock can be set. */
    private val today: Flow<DayList> =
        combine(
            reminders.observeReminders(setOf(ReminderStatus.PENDING, ReminderStatus.MISSED)),
            tasks.observeTasks(),
            memories.observeMemories(),
            profile.profile.map { PromptBuilder.zone(it) }.distinctUntilChanged()
        ) { due, runs, known, zone -> { now: Instant -> DayList.of(due, runs, known, now, zone) } }
            .flatMapLatest { listAt ->
                flow {
                    while (true) {
                        val list = listAt(Instant.ofEpochMilli(clock.now()))
                        emit(list)
                        delay((list.until - clock.now()).coerceIn(1, LONGEST_WAIT_MS))
                    }
                }
            }

    /** Null while there is no card: it is off, closed for today, or has nothing to show. */
    val day: StateFlow<DayList?> =
        settings.settings.map { it.dayCard to it.dayClosedOn }.distinctUntilChanged()
            .flatMapLatest { (on, closed) ->
                if (on) {
                    today.map { list ->
                        list.takeIf { it.lines.isNotEmpty() && it.day != closed }
                    }
                } else {
                    flowOf(null)
                }
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun close(day: LocalDate) = viewModelScope.launch { settings.update { it.copy(dayClosedOn = day) } }

    /** Calls [onChat] when the chat of that run still exists, and [onTasks] otherwise. */
    fun open(line: DayLine.Result, onChat: (String, String?) -> Unit, onTasks: () -> Unit) = viewModelScope.launch {
        val chat = line.chatId?.let { conversations.getConversation(it) }
        if (chat != null) onChat(chat.id, line.messageId) else onTasks()
    }

    private companion object {
        const val LONGEST_WAIT_MS = 60_000L
    }
}
