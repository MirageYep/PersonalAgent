package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.domain.model.AppSettings
import java.time.LocalTime

/** When Cupcake makes no sound by itself (PLAN §9.5.2), also across midnight. The same time twice means never. */
data class QuietHours(val from: LocalTime, val to: LocalTime) {
    operator fun contains(time: LocalTime): Boolean =
        if (from <= to) time >= from && time < to else time >= from || time < to
}

val AppSettings.quietHours: QuietHours get() = QuietHours(timeOf(quietFrom), timeOf(quietTo))

val AppSettings.checkInTime: LocalTime get() = timeOf(checkInAt)

/** The settings hold times of the day in minutes. */
fun LocalTime.toMinutes(): Int = toSecondOfDay() / 60

private fun timeOf(minutes: Int): LocalTime = LocalTime.MIN.plusMinutes(minutes.toLong())
