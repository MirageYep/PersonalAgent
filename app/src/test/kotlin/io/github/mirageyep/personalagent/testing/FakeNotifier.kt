package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.notify.TaskNotice
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Records what would be shown. */
class FakeNotifier : Notifier {
    var allowed = true
    val reminders = mutableListOf<Triple<Reminder, String?, Boolean>>()
    val cancelled = mutableListOf<String>()
    var cancelledAll = 0
    var channels = 0

    override fun createChannels() {
        channels++
    }

    override fun canNotify() = allowed

    override suspend fun showReminder(reminder: Reminder, threadTitle: String?, late: Boolean) {
        reminders += Triple(reminder, threadTitle, late)
    }

    override fun cancelReminder(id: String) {
        cancelled += id
    }

    val tasks = mutableListOf<TaskNotice>()

    override suspend fun showTask(notice: TaskNotice) {
        tasks += notice
    }

    /** The numbers of the check-ins that were shown. */
    val questions = mutableListOf<Int>()
    var onScreen = false

    override fun showCheckIn(question: Int): Boolean {
        if (onScreen || !allowed) return false
        return questions.add(question)
    }

    override fun cancelAll() {
        cancelledAll++
    }

    /** Waiting approvals by chat, and every call that was announced. */
    val waiting = LinkedHashMap<String, String>()
    val announced = mutableListOf<Pair<String, String>>()
    var approvalsCleared = 0

    /** Runs after a call is announced, before [approvalWaiting] returns. */
    var whileAnnouncing: suspend () -> Unit = {}

    override suspend fun approvalWaiting(
        conversationId: String,
        callId: String,
        threadTitle: String?,
        preview: ToolPreview
    ) {
        waiting[conversationId] = callId
        announced += conversationId to callId
        whileAnnouncing()
    }

    override fun approvalEnded(conversationId: String) {
        waiting.remove(conversationId)
    }

    override fun cancelApprovals() {
        approvalsCleared++
        waiting.clear()
    }
}

/** Keeps alarms in a map, as Android would: one per key. */
class FakeAlarmScheduler : AlarmScheduler {
    var exact = true
    val alarms = LinkedHashMap<AlarmKey, Long>()

    /** Those that do not wake the phone. */
    val quiet = LinkedHashMap<AlarmKey, Long>()

    override fun exactAllowed() = exact

    override fun schedule(key: AlarmKey, atMillis: Long) {
        alarms[key] = atMillis
    }

    override fun scheduleQuietly(key: AlarmKey, atMillis: Long) {
        quiet[key] = atMillis
    }

    override fun cancel(key: AlarmKey) {
        alarms.remove(key)
        quiet.remove(key)
    }
}

/** Set in chat c1. */
fun testReminder(id: String = "r1", dueAt: Long = 1_766_131_200_000, repeat: String? = null) = Reminder(
    id = id,
    text = "Stretch",
    dueAt = dueAt,
    zoneId = "UTC",
    sourceConversationId = "c1",
    createdAt = 1,
    updatedAt = 1,
    repeat = repeat
)

class MemReminders(vararg initial: Reminder) : ReminderRepository {
    val rows = MutableStateFlow(initial.associateBy { it.id })

    private fun byDue(list: Collection<Reminder>) = list.sortedBy { it.dueAt }

    override fun observeReminders(statuses: Set<ReminderStatus>) =
        rows.map { r -> byDue(r.values.filter { it.status in statuses }) }

    override fun observeForConversation(conversationId: String) =
        rows.map { r -> byDue(r.values.filter { it.sourceConversationId == conversationId }) }

    override suspend fun get(id: String) = rows.value[id]

    override suspend fun save(reminder: Reminder) = rows.update { it + (reminder.id to reminder) }

    override suspend fun withStatus(status: ReminderStatus) = byDue(rows.value.values.filter { it.status == status })

    override suspend fun count(status: ReminderStatus) = rows.value.values.count { it.status == status }
}
