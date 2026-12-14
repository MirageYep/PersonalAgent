package io.github.mirageyep.personalagent.domain.memory

import java.time.Instant
import java.time.ZoneId

object DateText {
    /** ISO date in the given zone. Absolute, so a prompt does not change from day to day. */
    fun day(at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toString()
}
