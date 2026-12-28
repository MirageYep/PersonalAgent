package io.github.mirageyep.personalagent.core.ui

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class FormatsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val english = speaking(Locale.US)
    private val chinese = speaking(Locale.SIMPLIFIED_CHINESE)
    private val evening = Instant.parse("2026-12-31T18:30:00Z").toEpochMilli()

    private fun speaking(locale: Locale): Context =
        app.createConfigurationContext(app.resources.configuration.apply { setLocale(locale) })

    private fun setClock(hours: String?) {
        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, hours)
    }

    /** English puts a narrow space before AM and PM. */
    private fun plain(text: String) = text.replace('\u202f', ' ')

    private fun Context.times() = listOf(
        clockTime(this, LocalTime.of(7, 5)),
        clockTime(this, evening),
        weekdayTime(this, evening),
        dateTime(this, evening)
    ).map(::plain)

    @Test
    fun `without a choice in Android, times are written as the language does`() {
        assertThat(english.times())
            .containsExactly("7:05 AM", "6:30 PM", "Thu 6:30 PM", "Dec 31, 2026, 6:30 PM").inOrder()
        assertThat(chinese.times())
            .containsExactly("07:05", "18:30", "周四18:30", "2026年12月31日 18:30").inOrder()
    }

    @Test
    fun `the choice of 12 or 24 hours in Android comes first`() {
        setClock("24")
        assertThat(english.times())
            .containsExactly("07:05", "18:30", "Thu 18:30", "Dec 31, 2026, 18:30").inOrder()
        setClock("12")
        assertThat(chinese.times())
            .containsExactly("上午7:05", "下午6:30", "周四下午6:30", "2026年12月31日 下午6:30").inOrder()
    }

    @Test
    fun `a date is that of the zone asked for, and a time never moves with it`() {
        assertThat(plain(dateTime(english, evening, ZoneId.of("Asia/Shanghai")))).isEqualTo("Jan 1, 2027, 2:30 AM")
        // Clocks in Berlin skip this time on one day of the year, but a daily task still shows it.
        assertThat(plain(clockTime(english, LocalTime.of(2, 30)))).isEqualTo("2:30 AM")
    }
}
