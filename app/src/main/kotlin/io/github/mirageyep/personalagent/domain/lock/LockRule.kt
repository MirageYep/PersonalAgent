package io.github.mirageyep.personalagent.domain.lock

/** When the app lock closes (PLAN §9.6.2). */
object LockRule {
    /** Minutes to choose from; 0 means at once. */
    val AFTER_MINUTES = listOf(0, 1, 5, 15)

    /** [leftAt] and [now] come from a clock that nobody can set. */
    fun locks(leftAt: Long, now: Long, afterMinutes: Int): Boolean = now - leftAt >= afterMinutes * 60_000L
}
