package io.github.mirageyep.personalagent.data.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeDarkColors
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeLightColors
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.widget.WidgetDay
import io.github.mirageyep.personalagent.domain.widget.WidgetKind
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real views, and where their taps lead. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WidgetBoardTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val board = AndroidWidgetBoard(context)
    private val manager = AppWidgetManager.getInstance(context)
    private val day = LocalDate.of(2026, 12, 28)
    private val at = day.atTime(14, 30).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun lines(vararg lines: DayLine, more: Int = 0) = WidgetDay.Lines(day, ZoneOffset.UTC, lines.toList(), more)

    private fun result(chat: String?, message: String? = "m", failed: Boolean = false) =
        DayLine.Result("News", at, failed, chat, message)

    private fun RemoteViews.view(): View = apply(context, FrameLayout(context))

    private fun day(day: WidgetDay, places: Int = 7) = board.picture(day, places, board.rowHeight(), false).view()

    private fun View.all(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())

    private fun View.texts() =
        all().filterIsInstance<TextView>().filter { it.isShownInside(this) }.map { it.text.toString() }.toList()

    private fun View.isShownInside(root: View): Boolean =
        visibility == View.VISIBLE && (this === root || (parent as? View)?.isShownInside(root) != false)

    private fun View.rows() = findViewById<ViewGroup>(R.id.widget_rows).children.toList()

    private fun View.tapped(): Intent {
        performClick()
        return shadowOf(this@WidgetBoardTest.context).nextStartedActivity
    }

    @Test
    fun `it says what the card on Home says`() {
        val shown =
            day(
                lines(
                    DayLine.Due("Call\nMom", at, missed = true),
                    DayLine.Due("Cake", at, missed = false),
                    result("c"),
                    result("c", failed = true),
                    DayLine.Goal("Run a marathon"),
                    more = 2
                )
            )
        val texts = shown.texts().map { it.replace('\u202f', ' ') }
        assertThat(texts)
            .containsExactly(
                "My day", "Mon, Dec 28", "Call Mom", "Missed · 2:30 PM", "Cake", "2:30 PM", "2 more under Tasks",
                "News", "Finished at 2:30 PM", "“News” could not run", "Run a marathon", "Goal"
            ).inOrder()
        assertThat(shown.findViewById<View>(R.id.widget_header).contentDescription.toString())
            .isEqualTo("My day, Monday, December 28")
        assertThat(day(lines()).texts()).containsExactly("My day", "Mon, Dec 28", "Nothing for today").inOrder()
        assertThat(day(lines(DayLine.Due("x".repeat(10_000), at, false))).texts()[2]).hasLength(120)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `with hidden details only numbers`() {
        val hidden = WidgetDay.Numbers(day, ZoneOffset.UTC, reminders = 3, next = at, results = 2)
        val texts = day(hidden).texts()
        assertThat(texts).contains("今天有 3 条提醒")
        assertThat(texts).contains("2 个任务已结束")
        assertThat(day(hidden, places = 1).rows()).hasSize(1)
        assertThat(day(WidgetDay.Numbers(day, ZoneOffset.UTC, 0, null, 0)).texts()).contains("今天没有安排")
    }

    @Test
    fun `every tap only opens Cupcake, each at its place`() {
        val shown =
            day(
                lines(
                    DayLine.Due("Cake", at, false),
                    result("a"),
                    result("b", message = null),
                    result(null),
                    DayLine.Goal("Goal")
                )
            )
        val rows = shown.rows().map { it.tapped() }
        assertThat(rows.map { it.action })
            .containsExactly(
                AppIntents.ACTION_OPEN_TASKS,
                AppIntents.ACTION_OPEN_CHAT,
                AppIntents.ACTION_OPEN_CHAT,
                AppIntents.ACTION_OPEN_TASKS,
                AppIntents.ACTION_OPEN_HOME
            ).inOrder()
        fun Intent.chat() =
            getStringExtra(AppIntents.EXTRA_CONVERSATION_ID) to getStringExtra(AppIntents.EXTRA_MESSAGE_ID)
        assertThat(rows[1].chat() to rows[2].chat()).isEqualTo(("a" to "m") to ("b" to null))
        assertThat(rows.map { it.identifier }.filter { "chat" in it.orEmpty() }.toSet()).hasSize(2)
        assertThat(shown.findViewById<View>(R.id.widget_header).tapped().action).isEqualTo(AppIntents.ACTION_OPEN_HOME)
        assertThat(board.write(true).view().tapped().action).isEqualTo(AppIntents.ACTION_NEW_THREAD)
        for (intent in rows) {
            assertThat(intent.`package`).isEqualTo(context.packageName)
            // Ids only, never a text.
            assertThat(intent.extras?.keySet().orEmpty())
                .containsNoneIn(listOf(Intent.EXTRA_TEXT, Intent.EXTRA_TITLE, Intent.EXTRA_SUBJECT))
        }
        val open = AppIntents.open(context, AppIntents.ACTION_OPEN_HOME, "widget/home")
        assertThat(shadowOf(open).flags and PendingIntent.FLAG_IMMUTABLE).isNotEqualTo(0)
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp", fontScale = 2f)
    fun `a row grows with the font`() {
        assertThat(board.rowHeight()).isGreaterThan(60f)
    }

    @Test
    fun `a lock screen gets numbers, whatever the settings say`() {
        val component = ComponentName(context, DayWidget::class.java)
        val shadow = shadowOf(manager)
        shadow.addBoundWidget(1, AppWidgetProviderInfo().apply { provider = component })
        assertThat(board.placed(WidgetKind.DAY) to board.placed(WidgetKind.WRITE)).isEqualTo(true to false)
        val numbers = WidgetDay.Numbers(day, ZoneOffset.UTC, 1, at, 0)
        board.showDay(lines(DayLine.Due("Cake", at, false)), numbers, wallpaper = false)
        assertThat(shadow.getViewFor(1).texts()).contains("Cake")
        val keyguard = AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
        manager.updateAppWidgetOptions(
            1,
            Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, keyguard) }
        )
        board.showDay(lines(DayLine.Due("Cake", at, false)), numbers, wallpaper = false)
        assertThat(shadow.getViewFor(1).texts()).doesNotContain("Cake")
    }

    @Test
    fun `the names of the receivers never change`() {
        // Android would remove every widget that is placed.
        val root = "io.github.mirageyep.personalagent.data.widget"
        assertThat(WriteWidget::class.java.name).isEqualTo("$root.WriteWidget")
        assertThat(DayWidget::class.java.name).isEqualTo("$root.DayWidget")
    }

    @Test
    fun `both descriptions of a widget differ only in the lock screen`() {
        for (name in listOf("widget_write_info", "widget_day_info")) {
            fun read(folder: String) =
                File("src/main/res/$folder/$name.xml").readLines().filterNot { it.startsWith("<!--") }
            assertThat(read("xml-v36").map { it.replace("home_screen|not_keyguard", "home_screen") })
                .isEqualTo(read("xml"))
            assertThat(read("xml-v36").joinToString()).contains("not_keyguard")
        }
    }

    @Test
    fun `the colors are those of the app`() {
        fun check(scheme: ColorScheme, folder: String) {
            val file = File("src/main/res/$folder/colors.xml").readText()
            val names =
                mapOf(
                    "widget_background" to scheme.surfaceContainerLow,
                    "widget_text" to scheme.onSurface,
                    "widget_muted" to scheme.onSurfaceVariant,
                    "widget_icon" to scheme.primary
                )
            for ((name, color) in names) {
                val hex = "#%06X".format(color.toArgb() and 0xFFFFFF)
                assertThat(file).contains("<color name=\"$name\">$hex</color>")
            }
        }
        check(CupcakeLightColors, "values")
        check(CupcakeDarkColors, "values-night")
    }
}
