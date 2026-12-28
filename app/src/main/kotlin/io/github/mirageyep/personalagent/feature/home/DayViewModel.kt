package io.github.mirageyep.personalagent.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.BriefRepository
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.today.BriefWriter
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import io.github.mirageyep.personalagent.domain.today.Moment
import io.github.mirageyep.personalagent.domain.today.Moments
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The sentences on the card. [text] is null when there are none that are true. */
data class BriefUi(val text: String? = null, val writing: Boolean = false, val failed: Boolean = false)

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
    briefs: BriefRepository,
    private val writer: BriefWriter,
    private val past: Moments,
    private val clock: Clock
) : ViewModel() {
    /** While Home shows, it is made anew when it is no longer right, and at least once a minute: a clock can be set. */
    private val today: Flow<DayList> =
        combine(
            reminders.observeReminders(setOf(ReminderStatus.PENDING, ReminderStatus.MISSED, ReminderStatus.FIRED)),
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

    private val shown: Flow<DayList?> =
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

    /** Null while the list is not shown: it is off, closed for today, or has nothing to show. */
    val day: StateFlow<DayList?> = shown.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** "On this day", looked up anew whenever Home comes back, so that nothing deleted shows. */
    val moments: StateFlow<List<Moment>> =
        combine(
            settings.settings,
            today.map { it.day to it.zone }.distinctUntilChanged()
        ) { s, (day, zone) ->
            if (s.moments && s.dayClosedOn != day) Look(day, zone, s.hiddenDays, s.journalId) else null
        }
            .distinctUntilChanged()
            .mapLatest { look ->
                look?.let {
                    val hidden = it.hidden.mapNotNull { d -> runCatching { LocalDate.parse(d) }.getOrNull() }.toSet()
                    past.of(it.day, it.zone, hidden, it.journalId)
                }.orEmpty()
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    /** What the entries depend on. */
    private data class Look(val day: LocalDate, val zone: ZoneId, val hidden: Set<String>, val journalId: String?)

    fun hide(day: LocalDate) =
        viewModelScope.launch { settings.update { it.copy(hiddenDays = it.hiddenDays + day.toString()) } }

    /** How the screen writes a time; null until it has said so. */
    private val times = MutableStateFlow<((LocalTime) -> String)?>(null)

    fun setTimes(format: (LocalTime) -> String) {
        times.value = format
    }

    /**
     * What the sentences are about. Each new list offers itself to the writer, also the first after Home came back. Not
     * [day], which would begin with what it showed last, perhaps yesterday. A failed try brings no new list, so the next
     * try waits for one.
     */
    private val toWrite =
        combine(
            settings.settings.map { it.dayText }.distinctUntilChanged(),
            shown,
            times
        ) { on, list, time -> if (on && list != null && time != null) list to time else null }
            .distinctUntilChanged()
            .onEach { about -> about?.let { (list, time) -> writer.offer(list, time) } }

    /** The sentences below the list. Null while they are off. They are written once Home shows the card. */
    val brief: StateFlow<BriefUi?> =
        combine(toWrite, briefs.observe(), writer.state) { about, saved, state ->
            val (list, time) = about ?: return@combine null
            BriefUi(
                text = saved?.takeIf { BriefWriter.isTrue(it, list, time) }?.text,
                writing = state == BriefWriter.State.WRITING,
                failed = state == BriefWriter.State.FAILED
            )
        }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun rewrite() {
        writer.rewrite(day.value ?: return, times.value ?: return)
    }

    /** Until tomorrow. */
    fun close() = viewModelScope.launch {
        val day = today.first().day
        settings.update { it.copy(dayClosedOn = day) }
    }

    /** Calls [onChat] when the chat of that run still exists, and [onTasks] otherwise. */
    fun open(line: DayLine.Result, onChat: (String, String?) -> Unit, onTasks: () -> Unit) = viewModelScope.launch {
        val chat = line.chatId?.let { conversations.getConversation(it) }
        if (chat != null) onChat(chat.id, line.messageId) else onTasks()
    }

    private companion object {
        const val LONGEST_WAIT_MS = 60_000L
    }
}
