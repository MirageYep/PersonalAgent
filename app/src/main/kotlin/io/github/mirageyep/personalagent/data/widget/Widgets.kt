package io.github.mirageyep.personalagent.data.widget

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.today.DayLists
import io.github.mirageyep.personalagent.domain.widget.WidgetDay
import io.github.mirageyep.personalagent.domain.widget.WidgetKind
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What is placed on the phone, and how a picture gets there. */
interface WidgetBoard {
    fun placed(kind: WidgetKind): Boolean

    fun showWrite(wallpaper: Boolean)

    /** [numbers] is for widgets that stand on a lock screen. */
    fun showDay(day: WidgetDay, numbers: WidgetDay, wallpaper: Boolean)
}

/**
 * Keeps the widgets right (PLAN §9.6.5). A signal only says that something changed, and every drawing reads everything
 * anew, one after the other. So the last one is always right.
 */
@Singleton
class Widgets
@Inject
constructor(
    private val board: WidgetBoard,
    private val days: DayLists,
    private val settings: SettingsRepository,
    private val alarms: AlarmScheduler,
    private val clock: Clock
) : AlarmHandler {
    override val kind = "widget"

    private val drawing = Mutex()

    /** As the last drawing found it. */
    private val placed = MutableStateFlow(emptySet<WidgetKind>())

    /** Runs as long as the app does. While no widget is placed it only waits for one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun watch() {
        val looks =
            settings.settings.map { listOf(it.appLock, it.lockNotifications, it.widgetGoals, it.dynamicColor) }
                .distinctUntilChanged()
        placed.flatMapLatest { kinds ->
            when {
                WidgetKind.DAY in kinds -> combine(looks, days.at) { _, _ -> }
                kinds.isNotEmpty() -> looks.map { }
                else -> emptyFlow()
            }
        }.conflate().collect { draw() }
    }

    /** Reads everything anew and draws what is placed. */
    suspend fun draw() = drawing.withLock {
        val kinds = WidgetKind.entries.filter(board::placed).toSet()
        placed.value = kinds
        if (WidgetKind.DAY !in kinds) alarms.cancel(NEXT_DAY)
        if (kinds.isEmpty()) return@withLock
        val now = settings.settings.first()
        if (WidgetKind.WRITE in kinds) board.showWrite(now.dynamicColor)
        if (WidgetKind.DAY in kinds) {
            val list = days.at.first()(Instant.ofEpochMilli(clock.now()))
            board.showDay(
                WidgetDay.of(list, hidden = now.appLock && now.lockNotifications, goals = now.widgetGoals),
                numbers = WidgetDay.of(list, hidden = true, goals = false),
                now.dynamicColor
            )
            alarms.scheduleQuietly(NEXT_DAY, list.day.plusDays(1).atStartOfDay(list.zone).toInstant().toEpochMilli())
        }
    }

    override suspend fun onAlarm(id: String) = draw()

    override suspend fun rescheduleAll() = draw()

    /** The widgets stay in their place. The emptied tables draw an empty day. */
    override suspend fun cancelAll() = alarms.cancel(NEXT_DAY)

    private companion object {
        val NEXT_DAY = AlarmKey("widget", "day")
    }
}
