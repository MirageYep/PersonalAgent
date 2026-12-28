package io.github.mirageyep.personalagent.screenshots

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.data.widget.AndroidWidgetBoard
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.widget.WidgetDay
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widgets as the home screen app draws them, from the real `RemoteViews`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w360dp-h500dp-xhdpi")
class WidgetScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val board = AndroidWidgetBoard(ApplicationProvider.getApplicationContext())
    private val day = LocalDate.of(2026, 12, 28)

    private fun at(hour: Int, minute: Int) = day.atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val full =
        WidgetDay.Lines(
            day,
            ZoneOffset.UTC,
            listOf(
                DayLine.Due("Take the parcel to the post office before it closes", at(9, 0), missed = true),
                DayLine.Due("Water the plants", at(14, 30), missed = false),
                DayLine.Due("Call Mom", at(18, 0), missed = false),
                DayLine.Result("Morning news", at(7, 31), failed = false, "c", "m"),
                DayLine.Result("Weekly reflection", at(8, 0), failed = true, "c", "m"),
                DayLine.Goal("Run a half marathon in spring")
            ),
            more = 2
        )
    private val hidden = WidgetDay.Numbers(day, ZoneOffset.UTC, reminders = 3, next = at(14, 30), results = 2)

    private fun snap(name: String, width: Int, height: Int, views: RemoteViews) {
        composeRule.setContent {
            // The home screen behind it.
            Box(Modifier.fillMaxSize().background(Color(0xFF7D8F9A)).padding(16.dp)) {
                AndroidView(
                    { context -> FrameLayout(context).also { it.addView(views.apply(context, it) as View) } },
                    Modifier.requiredSize(width.dp, height.dp)
                )
            }
        }
        composeRule.onRoot().captureRoboImage(
            "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)
            )
        )
    }

    /** With as many rows as the home screen app would choose for this height. */
    private fun day(name: String, shown: WidgetDay, width: Int = 328, height: Int = 220, wallpaper: Boolean = false) {
        val row = board.rowHeight()
        val rows = ((height - AndroidWidgetBoard.HEADER) / row).toInt().coerceIn(1, WidgetDay.MAX_ROWS)
        snap(name, width, height, board.picture(shown, rows, row, wallpaper))
    }

    @Test
    fun widget_write() = snap("widget_write", 328, 56, board.write(wallpaper = false))

    @Test
    @Config(qualifiers = "+night")
    fun widget_write_dark() = snap("widget_write_dark", 328, 56, board.write(wallpaper = false))

    @Test
    fun widget_day() = day("widget_day", full, height = 400)

    @Test
    @Config(qualifiers = "+night")
    fun widget_day_dark() = day("widget_day_dark", full)

    @Test
    @Config(qualifiers = "+zh-rCN")
    fun widget_day_zh() = day("widget_day_zh", full)

    @Test
    @Config(fontScale = 2f)
    fun widget_day_font2x() = day("widget_day_font2x", full, height = 400)

    @Test
    fun widget_day_small() = day("widget_day_small", full, width = 200, height = 110)

    @Test
    fun widget_day_empty() = day("widget_day_empty", full.copy(lines = emptyList(), more = 0))

    @Test
    fun widget_day_hidden() = day("widget_day_hidden", hidden)

    @Test
    @Config(qualifiers = "+zh-rCN-night")
    fun widget_day_hidden_zh() = day("widget_day_hidden_zh", hidden)

    @Test
    fun widget_day_wallpaper() = day("widget_day_wallpaper", full, wallpaper = true)
}
