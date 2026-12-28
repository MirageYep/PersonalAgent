package io.github.mirageyep.personalagent.feature.tasks

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Test

class ReminderDraftTest {
    private val zone = ZoneId.of("Europe/Berlin")

    /** A Monday. */
    private val now = at("2026-12-28T14:20")

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun row(due: String, repeat: String? = null) = ReminderRowUi(
        "r",
        "Water the plants",
        at(due).toEpochMilli(),
        zone.id,
        missed = false,
        conversationId = null,
        repeat = Recurrence.parse(repeat)
    )

    /** What saving stores after [change]. */
    private fun save(row: ReminderRowUi, change: ReminderDraft.() -> ReminderDraft = { this }): Pair<String?, String?> {
        val start = ReminderDraft.of(row, now, zone)
        val draft = start.change()
        val recurrence = draft.recurrence(start, row.repeat)
        return recurrence?.encode() to
            draft.first(recurrence, now, zone)?.atZone(zone)?.toLocalDateTime()?.toString()
    }

    @Test
    fun `a new reminder proposes the next full hour`() {
        fun start(local: String) = ReminderDraft.new(at(local), zone).run { date.atTime(time).toString() }
        assertThat(start("2026-12-28T14:20")).isEqualTo("2026-12-28T15:00")
        assertThat(start("2026-12-28T14:00")).isEqualTo("2026-12-28T15:00")
        assertThat(start("2026-12-31T23:30")).isEqualTo("2027-01-01T00:00")
        assertThat(ReminderDraft.new(now, zone).ready).isFalse()
    }

    @Test
    fun `after a missed time the sheet proposes the same time of day again`() {
        fun proposed(due: String) = ReminderDraft.of(row(due), now, zone).run { date.atTime(time).toString() }
        assertThat(proposed("2026-12-30T09:00")).isEqualTo("2026-12-30T09:00")
        assertThat(proposed("2026-12-20T18:00")).isEqualTo("2026-12-28T18:00")
        assertThat(proposed("2026-12-20T09:00")).isEqualTo("2026-12-29T09:00")
        assertThat(proposed("2026-12-28T14:20")).isEqualTo("2026-12-29T14:20")
    }

    @Test
    fun `a single reminder has one time, which must not have passed`() {
        assertThat(save(row("2026-12-28T15:00"))).isEqualTo(null to "2026-12-28T15:00")
        assertThat(save(row("2026-12-28T15:00")) { copy(time = LocalTime.of(14, 20)) }).isEqualTo(null to null)
        assertThat(save(row("2026-12-28T15:00")) { copy(time = LocalTime.of(14, 21)) })
            .isEqualTo(null to "2026-12-28T14:21")
    }

    @Test
    fun `a repeating one starts with its first match from the chosen time on`() {
        val saturday: ReminderDraft.() -> ReminderDraft = { copy(date = LocalDate.of(2027, 1, 2)) }
        val expected =
            mapOf(
                Repeat.DAILY to ("weekly 1234567 09:00" to "2027-01-02T09:00"),
                Repeat.WEEKDAYS to ("weekly 12345 09:00" to "2027-01-04T09:00"),
                Repeat.WEEKLY to ("weekly 6 09:00" to "2027-01-02T09:00"),
                Repeat.MONTHLY to ("monthly 2 09:00" to "2027-01-02T09:00"),
                Repeat.YEARLY to ("yearly 01-02 09:00" to "2027-01-02T09:00")
            )
        for ((repeat, saved) in expected) {
            assertWithMessage("$repeat").that(save(row("2026-12-30T09:00")) { saturday().copy(repeat = repeat) })
                .isEqualTo(saved)
        }
        // Today at a time that has passed: the next day.
        assertThat(save(row("2026-12-28T15:00")) { copy(time = LocalTime.of(9, 0), repeat = Repeat.DAILY) })
            .isEqualTo("weekly 1234567 09:00" to "2026-12-29T09:00")
        assertThat(save(row("2026-12-29T09:00", "weekly 1234567 09:00")) { copy(repeat = null) })
            .isEqualTo(null to "2026-12-29T09:00")
    }

    @Test
    fun `the days of a repeating one stay until somebody changes them`() {
        // The 28th of February stands in for the 31st.
        val month = row("2027-02-28T09:00", "monthly 31 09:00")
        assertThat(save(month)).isEqualTo("monthly 31 09:00" to "2027-02-28T09:00")
        assertThat(save(month) { copy(time = LocalTime.of(10, 0)) })
            .isEqualTo("monthly 31 10:00" to "2027-02-28T10:00")
        assertThat(save(month) { copy(date = LocalDate.of(2027, 2, 27)) })
            .isEqualTo("monthly 27 09:00" to "2027-02-27T09:00")
        assertThat(save(month) { copy(repeat = Repeat.WEEKLY) }).isEqualTo("weekly 7 09:00" to "2027-02-28T09:00")
        // Days that this sheet cannot offer, for example from a backup of a later version.
        assertThat(save(row("2026-12-30T09:00", "weekly 13 09:00")) { copy(text = "Water them") })
            .isEqualTo("weekly 13 09:00" to "2026-12-30T09:00")
    }

    @Test
    fun `the text goes on one line, and there is one`() {
        val draft = ReminderDraft.new(now, zone)
        assertThat(draft.copy(text = " Call\n  Mom ").cleanText).isEqualTo("Call Mom")
        assertThat(draft.copy(text = " Call\n  Mom ").ready).isTrue()
        assertThat(draft.copy(text = " \n ").ready).isFalse()
        assertThat(draft.copy(text = "x".repeat(201)).ready).isFalse()
    }
}
