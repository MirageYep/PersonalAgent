package io.github.mirageyep.personalagent.data.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.ui.clockTime
import io.github.mirageyep.personalagent.core.ui.longDay
import io.github.mirageyep.personalagent.core.ui.shortDay
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.widget.HomeWidgets
import io.github.mirageyep.personalagent.domain.widget.WidgetDay
import io.github.mirageyep.personalagent.domain.widget.WidgetKind
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.max

/**
 * Builds the pictures (PLAN §9.6.5). Texts come from here, because the home screen app would take them in the system's
 * language and not in Cupcake's. Colors are named and not worked out, so that they follow the phone's dark theme.
 */
class AndroidWidgetBoard
@Inject
constructor(@param:ApplicationContext private val context: Context) :
    WidgetBoard,
    HomeWidgets {
    /** Null on devices without a home screen for widgets. */
    private val manager: AppWidgetManager? get() = context.getSystemService(AppWidgetManager::class.java)

    private class Look(
        @param:ColorRes val background: Int,
        @param:ColorRes val text: Int,
        @param:ColorRes val muted: Int,
        @param:ColorRes val icon: Int
    )

    private fun look(wallpaper: Boolean) = if (wallpaper) {
        Look(
            R.color.widget_wallpaper_background,
            R.color.widget_wallpaper_text,
            R.color.widget_wallpaper_muted,
            R.color.widget_wallpaper_icon
        )
    } else {
        Look(R.color.widget_background, R.color.widget_text, R.color.widget_muted, R.color.widget_icon)
    }

    private fun component(kind: WidgetKind) = ComponentName(
        context,
        when (kind) {
            WidgetKind.WRITE -> WriteWidget::class.java
            WidgetKind.DAY -> DayWidget::class.java
        }
    )

    private fun ids(kind: WidgetKind): IntArray = manager?.getAppWidgetIds(component(kind)) ?: IntArray(0)

    override fun placed(kind: WidgetKind) = ids(kind).isNotEmpty()

    override val canAdd: Boolean get() = manager?.isRequestPinAppWidgetSupported == true

    override fun add(kind: WidgetKind): Boolean = try {
        manager?.requestPinAppWidget(component(kind), null, null) == true
    } catch (_: IllegalStateException) {
        // Cupcake is not on the screen any more.
        false
    }

    override fun showWrite(wallpaper: Boolean) {
        val views = write(wallpaper)
        ids(WidgetKind.WRITE).forEach { manager?.updateAppWidget(it, views) }
    }

    override fun showDay(day: WidgetDay, numbers: WidgetDay, wallpaper: Boolean) {
        for (id in ids(WidgetKind.DAY)) {
            val host = manager?.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY)
            val locked = host == AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            manager?.updateAppWidget(id, day(if (locked) numbers else day, wallpaper))
        }
    }

    internal fun write(wallpaper: Boolean): RemoteViews {
        val look = look(wallpaper)
        return RemoteViews(context.packageName, R.layout.widget_write).apply {
            background(look)
            text(R.id.widget_text, context.getString(R.string.composer_hint), look.muted)
            icon(R.drawable.ic_edit, look)
            setOnClickPendingIntent(
                android.R.id.background,
                AppIntents.open(context, AppIntents.ACTION_NEW_THREAD, "widget/write")
            )
        }
    }

    /** One layout for each number of rows. The home screen app takes the largest one that fits. */
    internal fun day(day: WidgetDay, wallpaper: Boolean): RemoteViews {
        val row = rowHeight()
        val most =
            when (day) {
                is WidgetDay.Lines -> WidgetDay.MAX_ROWS
                is WidgetDay.Numbers -> 2
            }
        return RemoteViews(
            (1..most).associate { rows -> SizeF(MIN_WIDTH, HEADER + rows * row) to picture(day, rows, row, wallpaper) }
        )
    }

    /** Two lines of text at the phone's font size, in dp. Each by itself: Android enlarges large text less. */
    internal fun rowHeight(): Float {
        val metrics = context.resources.displayMetrics
        val text =
            TEXT_SP.map { TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, it, metrics) / metrics.density }.sum()
        return max(MIN_ROW, text * LINE_HEIGHT + ROW_PADDING)
    }

    internal fun picture(day: WidgetDay, places: Int, height: Float, wallpaper: Boolean): RemoteViews {
        val look = look(wallpaper)
        val rows =
            when (day) {
                is WidgetDay.Lines -> day.rows(places).map { row(it, day.zone) }
                is WidgetDay.Numbers -> numbers(day).take(places)
            }
        return RemoteViews(context.packageName, R.layout.widget_day).apply {
            background(look)
            text(R.id.widget_title, context.getString(R.string.day_title), look.text)
            text(R.id.widget_date, shortDay(context, day.day), look.muted)
            setContentDescription(
                R.id.widget_header,
                context.getString(R.string.widget_day_header, longDay(context, day.day))
            )
            setOnClickPendingIntent(R.id.widget_header, home())
            setViewVisibility(R.id.widget_text, if (rows.isEmpty()) View.VISIBLE else View.GONE)
            text(R.id.widget_text, context.getString(R.string.widget_day_empty), look.muted)
            setOnClickPendingIntent(R.id.widget_text, home())
            removeAllViews(R.id.widget_rows)
            rows.forEach { addView(R.id.widget_rows, views(it, look, height)) }
        }
    }

    private class Shown(
        @param:DrawableRes val icon: Int?,
        val text: String,
        val second: String?,
        val tap: PendingIntent
    )

    private fun views(row: Shown, look: Look, height: Float) =
        RemoteViews(context.packageName, R.layout.widget_row).apply {
            setViewLayoutHeight(R.id.widget_row, height, TypedValue.COMPLEX_UNIT_DIP)
            if (row.icon == null) setViewVisibility(R.id.widget_icon, View.INVISIBLE) else icon(row.icon, look)
            text(R.id.widget_text, row.text, if (row.icon == null) look.muted else look.text)
            setViewVisibility(R.id.widget_second, if (row.second == null) View.GONE else View.VISIBLE)
            row.second?.let { text(R.id.widget_second, it, look.muted) }
            setOnClickPendingIntent(R.id.widget_row, row.tap)
        }

    /** With the icons and the words of the card on Home. */
    private fun row(row: WidgetDay.Row, zone: ZoneId): Shown = when (row) {
        is WidgetDay.More ->
            Shown(null, context.resources.getQuantityString(R.plurals.day_more, row.count, row.count), null, tasks())

        is WidgetDay.Line ->
            when (val line = row.line) {
                is DayLine.Due -> {
                    val time = time(line.at, zone)
                    val missed = context.getString(R.string.reminder_missed) + " · " + time
                    Shown(R.drawable.ic_alarm, line.text, if (line.missed) missed else time, tasks())
                }

                is DayLine.Result ->
                    if (line.failed) {
                        val failed = context.getString(R.string.notify_task_failed, line.name)
                        Shown(R.drawable.ic_error, failed, null, result(line))
                    } else {
                        val finished = context.getString(R.string.day_result, time(line.at, zone))
                        Shown(R.drawable.ic_check_circle, line.name, finished, result(line))
                    }

                is DayLine.Goal ->
                    Shown(R.drawable.ic_star, line.text, context.getString(R.string.memory_type_goal), home())
            }
    }

    private fun numbers(day: WidgetDay.Numbers): List<Shown> = listOfNotNull(
        day.reminders.takeIf { it > 0 }?.let { count ->
            Shown(
                R.drawable.ic_alarm,
                context.resources.getQuantityString(R.plurals.widget_day_reminders, count, count),
                day.next?.let { context.getString(R.string.widget_day_next, time(it, day.zone)) },
                tasks()
            )
        },
        day.results.takeIf { it > 0 }?.let { count ->
            val finished = context.resources.getQuantityString(R.plurals.widget_day_results, count, count)
            Shown(R.drawable.ic_check_circle, finished, null, tasks())
        }
    )

    private fun time(at: Long, zone: ZoneId) = clockTime(context, Instant.ofEpochMilli(at).atZone(zone).toLocalTime())

    private fun home() = AppIntents.open(context, AppIntents.ACTION_OPEN_HOME, "widget/home")

    private fun tasks() = AppIntents.open(context, AppIntents.ACTION_OPEN_TASKS, "widget/tasks")

    private fun result(line: DayLine.Result): PendingIntent {
        val chat = line.chatId ?: return tasks()
        return AppIntents.open(context, AppIntents.ACTION_OPEN_CHAT, "widget/chat/$chat/${line.messageId}") {
            putExtra(AppIntents.EXTRA_CONVERSATION_ID, chat)
            line.messageId?.let { putExtra(AppIntents.EXTRA_MESSAGE_ID, it) }
        }
    }

    private fun RemoteViews.background(look: Look) =
        setColorStateList(android.R.id.background, "setBackgroundTintList", look.background)

    private fun RemoteViews.icon(@DrawableRes icon: Int, look: Look) {
        setImageViewResource(R.id.widget_icon, icon)
        setColorStateList(R.id.widget_icon, "setImageTintList", look.icon)
    }

    /** Short and in one line: the whole picture has to fit into one message to the home screen app. */
    private fun RemoteViews.text(id: Int, text: String, @ColorRes color: Int) {
        setTextViewText(id, text.take(MAX_CHARS * 2).replace(LINE_BREAKS, " ").take(MAX_CHARS))
        setColor(id, "setTextColor", color)
    }

    internal companion object {
        /** The title with its padding, in dp. */
        const val HEADER = 52f
        const val MIN_WIDTH = 110f
        const val MIN_ROW = 48f
        const val ROW_PADDING = 8f
        const val LINE_HEIGHT = 1.38f
        const val MAX_CHARS = 120

        /** As in `widget_row.xml`. */
        private val TEXT_SP = listOf(14f, 12f)
        private val LINE_BREAKS = Regex("\\s+")
    }
}
