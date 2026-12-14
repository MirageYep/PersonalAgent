package io.github.mirageyep.personalagent.domain.threads

import io.github.mirageyep.personalagent.domain.model.Conversation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ThreadGroup { PINNED, TODAY, YESTERDAY, LAST_7_DAYS, OLDER }

object ThreadGroups {
    /** Groups in display order, each newest first; empty groups are left out. */
    fun of(conversations: List<Conversation>, now: Long, zone: ZoneId): List<Pair<ThreadGroup, List<Conversation>>> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val byGroup = conversations.sortedByDescending { it.activeAt }.groupBy { groupOf(it, today, zone) }
        return ThreadGroup.entries.mapNotNull { g -> byGroup[g]?.let { g to it } }
    }

    private fun groupOf(c: Conversation, today: LocalDate, zone: ZoneId): ThreadGroup {
        if (c.pinned) return ThreadGroup.PINNED
        val day = Instant.ofEpochMilli(c.activeAt).atZone(zone).toLocalDate()
        return when {
            !day.isBefore(today) -> ThreadGroup.TODAY
            day == today.minusDays(1) -> ThreadGroup.YESTERDAY
            !day.isBefore(today.minusDays(7)) -> ThreadGroup.LAST_7_DAYS
            else -> ThreadGroup.OLDER
        }
    }
}

val Conversation.activeAt: Long get() = lastMessageAt ?: createdAt
