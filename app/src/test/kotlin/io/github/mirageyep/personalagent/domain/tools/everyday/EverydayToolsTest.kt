package io.github.mirageyep.personalagent.domain.tools.everyday

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.CommandRisk
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.ToolScope
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.web.WebPageCache
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.FakeWebPageFetcher
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemNotes
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.testMemory
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

class EverydayToolsTest {
    private val now = ZonedDateTime.parse("2026-12-19T06:05:12Z").toInstant().toEpochMilli()
    private val clock = Clock { now }
    private var next = 0
    private val ids = IdGenerator { "n${next++}" }
    private val notes = MemNotes()
    private val memories = MemMemories()
    private val manager = MemoryManager(memories, MemConversations(), FakeMemoryScheduler(), clock, ids)
    private val web = FakeWebPageFetcher()
    private val reminderRows = MemReminders()
    private val alarms = FakeAlarmScheduler()
    private val notifier = FakeNotifier()
    private val reminders =
        RemindersManager(reminderRows, alarms, notifier, MemConversations(), MemProfile(), clock, ids)
    private val tools = EverydayToolExecutor(notes, manager, reminders, web, WebPageCache(clock), clock, ids)
    private val context =
        ToolContext(
            "c1",
            Workspace("~/cupcake"),
            60,
            replyMessageId = "reply",
            questionMessageId = "question",
            zone = ZoneId.of("Asia/Shanghai")
        )

    private suspend fun prepare(name: String, args: String) =
        tools.prepare(ToolCallRequest("call", name, args), context)

    private suspend fun run(name: String, args: String): ToolOutcome =
        (prepare(name, args) as Prepared.Ready).job.execute()

    private suspend fun error(name: String, args: String) = (prepare(name, args) as Prepared.Invalid).outcome.content

    private fun note(id: String, title: String, body: String, updatedAt: Long) =
        Note(id, title, body, createdAt = 1, updatedAt = updatedAt)

    @Test
    fun `specs follow the scope and the policies`() {
        val all = ToolScope(coding = false, everyday = true, notes = true, memory = true)
        assertThat(tools.specs(AppSettings(), all).map { it.name })
            .containsExactlyElementsIn(EverydayTools.names).inOrder()
        assertThat(tools.specs(AppSettings(), all.copy(notes = false, memory = false)).map { it.name })
            .containsExactly(EverydayTools.GET_TIME, EverydayTools.WEB_FETCH, EverydayTools.CREATE_REMINDER).inOrder()
        val off = AppSettings(toolPolicies = mapOf(EverydayTools.GET_TIME to ToolPolicy.OFF))
        assertThat(tools.specs(off, all).map { it.name }).doesNotContain(EverydayTools.GET_TIME)
    }

    @Test
    fun `get_time uses the user's zone or the one asked for`() = runTest {
        val ready = prepare(EverydayTools.GET_TIME, "{}") as Prepared.Ready
        assertThat(ready.kind).isEqualTo(ToolKind.READ)
        assertThat(ready.preview).isEqualTo(ToolPreview.Read(EverydayTools.GET_TIME, "Asia/Shanghai"))
        assertThat(ready.job.execute().content).startsWith("2026-12-19T14:05:12+08:00\n")
        assertThat(run(EverydayTools.GET_TIME, """{"timezone":"Europe/Berlin"}""").content)
            .startsWith("2026-12-19T07:05:12+01:00\n")
        assertThat(error(EverydayTools.GET_TIME, """{"timezone":"Mars/Base"}"""))
            .isEqualTo("Error: \"Mars/Base\" is not a time zone. Use an IANA name such as Europe/Berlin.")
    }

    @Test
    fun `save_note creates, appends and replaces, linking new notes to the reply`() = runTest {
        val saved = run(EverydayTools.SAVE_NOTE, """{"text":"Milk\nEggs","title":"Shopping list"}""")
        assertThat(saved.content).isEqualTo("Saved note \"Shopping list\" (id: n0).")
        assertThat(saved.details.outcome to saved.details.itemId).isEqualTo("saved" to "n0")
        val stored = notes.get("n0")!!
        assertThat(listOf(stored.body, stored.sourceConversationId, stored.sourceMessageId))
            .containsExactly("Milk\nEggs", "c1", "reply").inOrder()

        assertThat(run(EverydayTools.SAVE_NOTE, """{"text":"Bread","note_id":"n0","append":true}""").content)
            .isEqualTo("Added to note \"Shopping list\" (id: n0).")
        assertThat(notes.get("n0")!!.body).isEqualTo("Milk\nEggs\nBread")
        assertThat(run(EverydayTools.SAVE_NOTE, """{"text":"Tea","note_id":"n0","title":"Drinks"}""").content)
            .isEqualTo("Replaced the text of note \"Drinks\" (id: n0).")
        assertThat(notes.get("n0")!!.title to notes.get("n0")!!.body).isEqualTo("Drinks" to "Tea")
    }

    @Test
    fun `save_note derives titles and checks its limits`() = runTest {
        val long = "Remember to book the train tickets for the family trip to Hangzhou next spring"
        run(EverydayTools.SAVE_NOTE, """{"text":"\n\n  $long\nsecond line"}""")
        assertThat(notes.get("n0")!!.title).isEqualTo("Remember to book the train tickets for the family trip to…")
        assertThat(EverydayToolExecutor.titleOf("Short")).isEqualTo("Short")

        assertThat(error(EverydayTools.SAVE_NOTE, """{"text":"   "}""")).isEqualTo("Error: text is empty.")
        assertThat(error(EverydayTools.SAVE_NOTE, """{"text":"${"x".repeat(20_001)}"}"""))
            .isEqualTo("Error: text is longer than 20000 characters.")
        assertThat(error(EverydayTools.SAVE_NOTE, """{"text":"x","title":"${"t".repeat(101)}"}"""))
            .isEqualTo("Error: title is longer than 100 characters.")
        assertThat(
            error(EverydayTools.SAVE_NOTE, """{"text":"x","append":true}""")
        ).isEqualTo("Error: append needs note_id.")
        assertThat(error(EverydayTools.SAVE_NOTE, """{"text":"x","note_id":"nope"}"""))
            .isEqualTo("Error: there is no note with id nope; find it with search_notes.")
        assertThat(error(EverydayTools.SAVE_NOTE, "{}")).isEqualTo("Error: text is required.")
    }

    @Test
    fun `a note that looks like a secret asks first`() = runTest {
        val ready = prepare(
            EverydayTools.SAVE_NOTE,
            """{"text":"key sk-test-1234567890abcdefghij"}"""
        ) as Prepared.Ready
        assertThat(ready.askReason).isEqualTo(AskReason.LOOKS_SECRET)
        assertThat((ready.preview as ToolPreview.NoteChange).risks).containsExactly(CommandRisk.SECRET)
        val plain = prepare(EverydayTools.SAVE_NOTE, """{"text":"Buy milk"}""") as Prepared.Ready
        assertThat(plain.askReason).isNull()
        assertThat(plain.kind).isEqualTo(ToolKind.WRITE)
    }

    @Test
    fun `search_notes finds every word, title matches first, Chinese included`() = runTest {
        notes.save(note("a", "Recipes", "The boiler man comes Tuesday", 3))
        notes.save(note("b", "Boiler service", "Last serviced in October by Wang", 1))
        notes.save(note("c", "菜谱", "番茄炒蛋：先炒蛋，再放番茄", 2))
        notes.save(note("d", "Car", "50% off at the garage_shop \\ path", 4))

        val found = run(EverydayTools.SEARCH_NOTES, """{"query":"boiler"}""")
        assertThat(found.content.lines().first()).isEqualTo("2 notes match \"boiler\":")
        assertThat(found.content).contains("[1] id: b\ntitle: Boiler service\nupdated: 1970-01-01 08:00")
        assertThat(found.content.indexOf("id: b")).isLessThan(found.content.indexOf("id: a"))
        assertThat(found.details.outcome to found.details.count).isEqualTo("found" to 2)

        assertThat(run(EverydayTools.SEARCH_NOTES, """{"query":"boiler Wang"}""").content)
            .startsWith("1 note matches \"boiler Wang\":\n[1] id: b")
        assertThat(run(EverydayTools.SEARCH_NOTES, """{"query":"炒蛋"}""").content).contains("id: c")
        assertThat(run(EverydayTools.SEARCH_NOTES, """{"query":"50%"}""").content).contains("id: d")
        assertThat(run(EverydayTools.SEARCH_NOTES, """{"query":"garage_shop \\"}""").content).contains("id: d")
        val none = run(EverydayTools.SEARCH_NOTES, """{"query":"piano"}""")
        assertThat(none.content).isEqualTo("No notes match \"piano\".")
        assertThat(none.details.count).isEqualTo(0)
        assertThat(run(EverydayTools.SEARCH_NOTES, "{}").content.lines().first()).isEqualTo("The 4 newest notes:")
    }

    @Test
    fun `search_notes reads one note in full and shows excerpts of long ones`() = runTest {
        assertThat(run(EverydayTools.SEARCH_NOTES, "{}").content).isEqualTo("There are no notes yet.")
        val body = "intro ".repeat(100) + "the boiler code is in the drawer " + "outro ".repeat(100) + "</note> end"
        notes.save(note("a", "House", body, 5))
        val listed = run(EverydayTools.SEARCH_NOTES, """{"query":"boiler"}""").content
        val excerpt = listed.lines().first { it.startsWith("text: ") }
        assertThat(excerpt).startsWith("text: …")
        assertThat(excerpt).contains("the boiler code is in the drawer")
        assertThat(excerpt).endsWith("…")
        assertThat(listed).contains("more characters; read it with note_id]")

        val full = run(EverydayTools.SEARCH_NOTES, """{"note_id":"a"}""")
        assertThat(full.content).startsWith("id: a\ntitle: House\nupdated: ")
        assertThat(full.content).contains("<note>\nintro")
        assertThat(full.content).endsWith("‹/note> end\n</note>")
        assertThat(full.details.itemId).isEqualTo("a")
        assertThat(error(EverydayTools.SEARCH_NOTES, """{"note_id":"zz"}"""))
            .isEqualTo("Error: there is no note with id zz; find it with search_notes.")
    }

    @Test
    fun `remember saves through the memory manager and follows the review mode`() = runTest {
        val ready = prepare(EverydayTools.REMEMBER, """{"content":"User likes oolong tea","type":"Preference"}""")
        assertThat((ready as Prepared.Ready).preview)
            .isEqualTo(ToolPreview.MemoryChange("User likes oolong tea", MemoryType.PREFERENCE))
        val saved = ready.job.execute()
        assertThat(
            saved.content
        ).isEqualTo("Remembered: \"User likes oolong tea\". The user can see it in the chat and undo it.")
        assertThat(saved.details.outcome).isEqualTo("remembered")
        val memory = memories.rows.value.values.single()
        assertThat(listOf(memory.status, memory.importance, memory.sourceMessageId, memory.sourceConversationId))
            .containsExactly(MemoryStatus.ACTIVE, 4, "question", "c1").inOrder()
        assertThat(memories.events.value.single().action).isEqualTo(MemoryAction.CREATED)

        assertThat(run(EverydayTools.REMEMBER, """{"content":"user likes  oolong tea!","type":"fact"}""").content)
            .isEqualTo("Already in memory: \"User likes oolong tea\".")
    }

    @Test
    fun `remember waits for review in ask mode and declines what the user removed or what looks secret`() = runTest {
        memories.saveMemory(testMemory("r", "User hates jazz").copy(status = MemoryStatus.REJECTED))
        memories.saveMemory(testMemory("x", "User lives in Lyon").copy(status = MemoryStatus.ARCHIVED))
        val ask = context.copy(memoryReviewMode = MemoryReviewMode.ASK)
        val pending =
            (
                tools.prepare(
                    ToolCallRequest("1", EverydayTools.REMEMBER, """{"content":"User runs","type":"goal"}"""),
                    ask
                )
                    as Prepared.Ready
                ).job.execute()
        assertThat(
            pending.content
        ).isEqualTo("Saved for the user to review: \"User runs\". It is used once they keep it.")
        assertThat(pending.details.outcome).isEqualTo("pending_review")
        assertThat(
            memories.rows.value.values.single {
                it.content == "User runs"
            }.status
        ).isEqualTo(MemoryStatus.PENDING)

        assertThat(run(EverydayTools.REMEMBER, """{"content":"User hates jazz","type":"preference"}""").content)
            .isEqualTo("Not saved: the user discarded this before.")
        assertThat(run(EverydayTools.REMEMBER, """{"content":"User lives in Lyon","type":"fact"}""").content)
            .isEqualTo("Not saved: the user asked to forget this before.")
        val secret =
            run(EverydayTools.REMEMBER, """{"content":"User's key is sk-test-1234567890abcdefghij","type":"fact"}""")
        assertThat(secret.content)
            .isEqualTo("Not saved: it looks like a password, key or card number, which Cupcake never stores.")
        assertThat(secret.status).isEqualTo(ToolRunStatus.OK)
        assertThat(error(EverydayTools.REMEMBER, """{"content":"${"a ".repeat(101)}","type":"fact"}"""))
            .isEqualTo("Error: content is longer than 200 characters; save one short fact per call.")
        assertThat(error(EverydayTools.REMEMBER, """{"content":"x","type":"secret"}"""))
            .isEqualTo("Error: type must be one of fact, preference, person, goal, event, instruction.")
    }

    @Test
    fun `stopping a call reports it`() = runTest {
        val ready = prepare(EverydayTools.GET_TIME, "{}") as Prepared.Ready
        assertThat(ready.job.stop()).isEqualTo(ToolOutcome(ToolRunStatus.CANCELLED, "Stopped by the user."))
    }

    @Test
    fun `create_reminder sets a reminder in the user's zone and repeats when it is`() = runTest {
        // now is Saturday 2026-12-19 14:05:12 in Shanghai.
        val ready = prepare(EverydayTools.CREATE_REMINDER, """{"text":"Call  Mom\nsoon","due_at":"2026-12-24T18:00"}""")
        assertThat((ready as Prepared.Ready).kind).isEqualTo(ToolKind.WRITE)
        val preview = ready.preview as ToolPreview.ReminderChange
        assertThat(preview.text to preview.zone).isEqualTo("Call Mom soon" to "Asia/Shanghai")
        val outcome = ready.job.execute()
        assertThat(outcome.content)
            .isEqualTo(
                "Reminder set for Thursday, 24 December 2026 at 18:00 (Asia/Shanghai), in 5 days 3 hours: \"Call Mom soon\"."
            )
        val r = reminderRows.rows.value.values.single()
        assertThat(outcome.details.outcome to outcome.details.itemId).isEqualTo("set" to r.id)
        assertThat(outcome.details.dueAt).isEqualTo(r.dueAt)
        assertThat(r.sourceConversationId to r.sourceMessageId).isEqualTo("c1" to "reply")
        assertThat(alarms.alarms.values.single()).isEqualTo(r.dueAt)
    }

    @Test
    fun `create_reminder repeats from the first match on, and says how`() = runTest {
        // now is Saturday 2026-12-19 14:05:12 in Shanghai.
        suspend fun set(args: String) = run(EverydayTools.CREATE_REMINDER, """{"text":"x",$args}""")
        val cases =
            listOf(
                Triple(
                    """"in_minutes":1,"repeat":"daily"""",
                    "weekly 1234567 14:06",
                    "Saturday, 19 December 2026 at 14:06 (Asia/Shanghai), in 1 minute: \"x\". It repeats every day."
                ),
                // Neither a Saturday nor a Sunday is a weekday.
                Triple(
                    """"due_at":"2026-12-20T08:00","repeat":"weekdays"""",
                    "weekly 12345 08:00",
                    "Monday, 21 December 2026 at 08:00 (Asia/Shanghai), in 1 day 17 hours: \"x\". " +
                        "It repeats every day from Monday to Friday."
                ),
                // Midnight in Berlin is seven in the morning in Shanghai.
                Triple(
                    """"due_at":"2026-12-22T00:00+01:00","repeat":"Weekly"""",
                    "weekly 2 07:00",
                    "Tuesday, 22 December 2026 at 07:00 (Asia/Shanghai), in 2 days 16 hours: \"x\". " +
                        "It repeats every Tuesday."
                ),
                Triple(
                    """"due_at":"2026-12-31T09:30:20","repeat":"monthly"""",
                    "monthly 31 09:30",
                    "Thursday, 31 December 2026 at 09:30 (Asia/Shanghai), in 11 days 19 hours: \"x\". " +
                        "It repeats every month on day 31, in shorter months on the last day."
                ),
                Triple(
                    """"due_at":"2027-02-28 08:00","repeat":"yearly"""",
                    "yearly 02-28 08:00",
                    "Sunday, 28 February 2027 at 08:00 (Asia/Shanghai), in 70 days 17 hours: \"x\". " +
                        "It repeats every year on 28 February."
                )
            )
        for ((args, stored, text) in cases) {
            reminderRows.rows.value = emptyMap()
            val outcome = set(args)
            assertThat(outcome.content).isEqualTo("Reminder set for $text")
            val r = reminderRows.rows.value.values.single()
            assertThat(r.repeat).isEqualTo(stored)
            assertThat(outcome.details.dueAt).isEqualTo(r.dueAt)
        }
        val ready = prepare(EverydayTools.CREATE_REMINDER, """{"text":"x",${cases[1].first}}""") as Prepared.Ready
        assertThat((ready.preview as ToolPreview.ReminderChange).repeat?.encode()).isEqualTo("weekly 12345 08:00")

        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","in_minutes":5,"repeat":"hourly"}"""))
            .isEqualTo("Error: repeat must be one of daily, weekdays, weekly, monthly, yearly.")
        assertThat(
            error(EverydayTools.CREATE_REMINDER, """{"text":"x","due_at":"2026-12-19T14:00","repeat":"daily"}""")
        ).startsWith("Error: that time has passed")
        assertThat(set(""""in_minutes":5,"repeat":" """").content).doesNotContain("repeats")
    }

    @Test
    fun `create_reminder says when the time may be late or notifications are off`() = runTest {
        alarms.exact = false
        notifier.allowed = false
        val outcome = run(EverydayTools.CREATE_REMINDER, """{"text":"Stretch","in_minutes":1}""")
        assertThat(outcome.content)
            .isEqualTo(
                "Reminder set for Saturday, 19 December 2026 at 14:06 (Asia/Shanghai), in 1 minute: \"Stretch\"." +
                    " Exact alarms are not allowed on this phone, so it may come up to an hour late." +
                    " Notifications are off for Cupcake, so it will only show in the app until the user allows them."
            )
    }

    @Test
    fun `create_reminder checks its arguments`() = runTest {
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x"}"""))
            .isEqualTo("Error: give exactly one of due_at or in_minutes.")
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","due_at":"2026-12-24T18:00","in_minutes":5}"""))
            .isEqualTo("Error: give exactly one of due_at or in_minutes.")
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","due_at":"tomorrow"}"""))
            .isEqualTo("Error: due_at must look like 2026-12-24T18:00, optionally with Z or an offset such as +08:00.")
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","due_at":"2026-12-19T14:00"}"""))
            .isEqualTo(
                "Error: that time has passed (it is now Saturday 14:05 in Asia/Shanghai). Pick a later time or ask the user."
            )
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","due_at":"2028-01-01T10:00"}"""))
            .isEqualTo("Error: reminders can be at most one year ahead.")
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","in_minutes":0}"""))
            .isEqualTo("Error: in_minutes must be 1 to 525600.")
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"${"x".repeat(201)}","in_minutes":5}"""))
            .isEqualTo("Error: text is longer than 200 characters.")
        repeat(100) {
            reminders.create("r$it", java.time.Instant.ofEpochMilli(now + 3_600_000), ZoneId.of("UTC"), null, null)
        }
        assertThat(error(EverydayTools.CREATE_REMINDER, """{"text":"x","in_minutes":5}"""))
            .isEqualTo("Error: 100 reminders are already set; the user has to cancel some first.")
    }

    @Test
    fun `a reminder whose text looks like a secret asks first`() = runTest {
        val ready =
            prepare(
                EverydayTools.CREATE_REMINDER,
                """{"text":"PIN card 4111 1111 1111 1111","in_minutes":5}"""
            ) as Prepared.Ready
        assertThat(ready.askReason).isEqualTo(AskReason.LOOKS_SECRET)
        assertThat((ready.preview as ToolPreview.ReminderChange).risks).containsExactly(CommandRisk.SECRET)
    }
}
