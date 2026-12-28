package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import java.time.LocalTime
import org.junit.Test

class QuietHoursTest {
    private fun hours(from: String, to: String) = QuietHours(LocalTime.parse(from), LocalTime.parse(to))

    private fun QuietHours.at(vararg times: String) = times.map { LocalTime.parse(it) in this }

    @Test
    fun `they begin with their first minute and end before the last one, also across midnight`() {
        assertThat(hours("13:00", "14:30").at("12:59", "13:00", "14:29:59", "14:30", "23:00"))
            .containsExactly(false, true, true, false, false).inOrder()
        assertThat(hours("22:00", "07:00").at("21:59:59", "22:00", "23:59", "00:00", "06:59", "07:00", "12:00"))
            .containsExactly(false, true, true, true, true, false, false).inOrder()
        assertThat(hours("22:00", "00:00").at("23:59", "00:00")).containsExactly(true, false).inOrder()
    }

    @Test
    fun `the same time twice means none`() {
        assertThat(hours("07:00", "07:00").at("06:59", "07:00", "07:01")).doesNotContain(true)
    }

    @Test
    fun `the settings hold minutes, and a number that is no time does no harm`() {
        assertThat(AppSettings().quietHours).isEqualTo(hours("22:00", "07:00"))
        assertThat(AppSettings().checkInTime).isEqualTo(LocalTime.of(20, 0))
        assertThat(LocalTime.of(23, 59, 30).toMinutes()).isEqualTo(1_439)
        assertThat(AppSettings(quietFrom = 5_000, quietTo = -1).quietHours).isEqualTo(hours("11:20", "23:59"))
    }
}
