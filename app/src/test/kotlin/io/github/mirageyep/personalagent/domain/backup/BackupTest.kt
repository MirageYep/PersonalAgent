package io.github.mirageyep.personalagent.domain.backup

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import io.github.mirageyep.personalagent.testing.testTask
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.fail
import org.junit.Test

class BackupTest {
    private companion object {
        const val NOW = 1_000_000L
    }

    private val provider =
        testProvider().copy(
            headers = listOf(HeaderSpec("X-Title", "Cupcake"), HeaderSpec("X-Key", "sk-test-hidden", secret = true))
        )

    private fun message(id: String, parent: String?, seq: Int, thread: String = "c1", text: String = "Text $id") =
        Message(
            id = id,
            conversationId = thread,
            parentId = parent,
            seq = seq,
            role = if (seq % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
            status = MessageStatus.COMPLETE,
            providerId = "p1",
            modelRef = "m1",
            createdAt = 100L + seq,
            parts = listOf(MessagePart("$id-0", id, 0, PartType.TEXT, text = text))
        )

    private val custom =
        Persona("mine", "Fox", "🦊", null, "Be a fox.", "m1", null, true, "Hi", false, false, 9, 1, 2)

    private val sample =
        Backup(
            exportedAt = "2026-12-14T10:00:00Z",
            appVersion = "0.1.0",
            providers = listOf(BackupProvider.of(provider)),
            models = listOf(testModel()),
            personas = listOf(custom),
            threads =
                listOf(
                    testConversation("c1", 5).copy(
                        personaId = "mine",
                        modelOverrideRef = "m1",
                        activeLeafId = "b",
                        memoryCursorMessageId = "b"
                    )
                ),
            messages =
                listOf(
                    message("a", null, 0).let { m ->
                        m.copy(
                            parts =
                                m.parts +
                                    MessagePart(
                                        "a-1",
                                        "a",
                                        1,
                                        PartType.IMAGE,
                                        mimeType = "image/jpeg",
                                        localPath = "pic.jpg",
                                        width = 4,
                                        height = 3
                                    )
                        )
                    },
                    message("b", "a", 1).copy(
                        usage = TokenUsage(inputTokens = 12, outputTokens = 3),
                        stopReason = StopReason.END_TURN,
                        memoryIdsUsed = listOf("k1")
                    )
                ),
            memories = listOf(
                testMemory("k1", "User likes tea").copy(sourceConversationId = "c1", sourceMessageId = "a")
            ),
            profile = UserProfile(preferredName = "Alex"),
            settings = AppSettings(activeModelRef = "m1", defaultPersonaId = "mine", recentModelRefs = listOf("m1"))
        )

    /** Uses every field added for coding tools. */
    private val toolSample =
        sample.copy(
            personas = listOf(custom.copy(toolsEnabled = true)),
            threads =
                sample.threads.map {
                    it.copy(
                        toolsEnabled = true,
                        workspaceDir = "demo",
                        toolGrants = listOf(CodingTools.RUN_SHELL)
                    )
                },
            messages =
                sample.messages.map { m ->
                    if (m.id != "b") {
                        m
                    } else {
                        m.copy(
                            parts =
                                m.parts +
                                    MessagePart(
                                        "b-1",
                                        "b",
                                        1,
                                        PartType.TOOL_CALL,
                                        toolCallId = "call_1",
                                        toolName = CodingTools.RUN_SHELL,
                                        toolArgsJson = """{"command":"ls"}"""
                                    ) +
                                    MessagePart(
                                        "b-2",
                                        "b",
                                        2,
                                        PartType.TOOL_RESULT,
                                        text = "exit_code: 0",
                                        toolCallId = "call_1",
                                        toolName = CodingTools.RUN_SHELL,
                                        toolResultJson = """{"exitCode":0}""",
                                        toolStatus = ToolRunStatus.OK
                                    )
                        )
                    }
                },
            settings =
                sample.settings.copy(
                    toolPolicies =
                        mapOf(
                            CodingTools.READ_FILE to ToolPolicy.ASK,
                            CodingTools.LIST_DIR to ToolPolicy.AUTO,
                            CodingTools.RUN_SHELL to ToolPolicy.AUTO,
                            CodingTools.EDIT_FILE to ToolPolicy.OFF,
                            "format_disk" to ToolPolicy.AUTO
                        ),
                    toolMaxSteps = 24,
                    toolTimeoutSec = 300,
                    termuxWorkspace = "~/code"
                )
        )

    /**
     * Adds every field added for everyday tools (schema 5), prompt caching (schema 6), prices (schema 9), modes
     * (schema 10) and tasks (schema 11) to [toolSample].
     */
    private val everydaySample =
        toolSample.copy(
            providers =
                listOf(
                    BackupProvider.of(
                        provider.copy(options = provider.options.copy(webSearch = false, promptCaching = true))
                    )
                ),
            messages =
                toolSample.messages.map { m ->
                    if (m.id != "b") {
                        m.copy(taskId = "t1".takeIf { m.role == MessageRole.USER })
                    } else {
                        val replay = { json: String ->
                            MessagePart(
                                id = "",
                                messageId = "b",
                                idx = 0,
                                type = PartType.TEXT,
                                replayFormat = ApiFormat.ANTHROPIC_MESSAGES,
                                replayModelId = "claude-sonnet-5-5",
                                replayJson = json
                            )
                        }
                        m.copy(
                            usage =
                                m.usage!!.copy(webSearchRequests = 1, cacheWriteTokens = 600, cacheWrite1hTokens = 400),
                            parts =
                                m.parts +
                                    replay("""{"type":"server_tool_use","id":"srvtoolu_1"}""").copy(
                                        id = "b-3",
                                        idx = 3,
                                        type = PartType.SERVER_TOOL_CALL,
                                        text = "[Searched the web for \"weather\"]",
                                        toolCallId = "srvtoolu_1",
                                        toolName = "web_search",
                                        toolArgsJson = """{"query":"weather"}"""
                                    ) +
                                    replay("""{"type":"web_search_tool_result","tool_use_id":"srvtoolu_1"}""").copy(
                                        id = "b-4",
                                        idx = 4,
                                        type = PartType.SERVER_TOOL_RESULT,
                                        text = "[Web search results:\n1. Weather — https://example.com/w]",
                                        toolCallId = "srvtoolu_1",
                                        toolName = "web_search",
                                        toolResultJson =
                                            """{"sources":[{"url":"https://example.com/w","title":"Weather"}]}""",
                                        toolStatus = ToolRunStatus.OK
                                    ) +
                                    replay("""{"type":"text","text":"Sunny","citations":[]}""").copy(
                                        id = "b-5",
                                        idx = 5,
                                        text = "Sunny",
                                        citationsJson =
                                            """[{"url":"https://example.com/w","title":"Weather","citedText":"Sun"}]"""
                                    )
                        )
                    }
                },
            settings =
                toolSample.settings.copy(
                    everydayTools = false,
                    webFetchLocalNetwork = true,
                    webSearch = false,
                    webSearchMaxUses = 10,
                    approvalNotifications = false,
                    promptCache = PromptCacheMode.FIVE_MINUTES,
                    checkIn = true,
                    checkInAt = 1_290,
                    quietFrom = 60,
                    quietTo = 480,
                    journal = true,
                    journalId = "c1",
                    dayCard = true,
                    dayText = true,
                    moments = true,
                    hiddenDays = setOf("2025-12-28"),
                    memoryTidy = true,
                    lifeMapAuto = true,
                    encryptBackups = true
                ),
            notes = listOf(Note("n1", "Boiler", "Serviced in October", "c1", "b", createdAt = 7, updatedAt = 8)),
            reminders =
                listOf(
                    Reminder(
                        "r1",
                        "Call Mom",
                        dueAt = 2_000_000,
                        zoneId = "Asia/Shanghai",
                        sourceConversationId = "c1",
                        sourceMessageId = "b",
                        createdAt = 7,
                        updatedAt = 7,
                        repeat = "weekly 7 18:00"
                    )
                ),
            threads = toolSample.threads.map {
                it.copy(taskId = "t1", summary = "They talked about tea.", summaryThroughId = "b")
            },
            models =
                toolSample.models.map {
                    it.copy(
                        pricing = it.pricing?.copy(longPrompt = LongPromptPrice(200_000, 2.0, 1.5)),
                        pricingUpdatedAt = 9
                    )
                },
            usage =
                listOf(
                    UsageEvent(
                        "u1",
                        at = 8,
                        UsagePurpose.CHAT,
                        "p1",
                        "claude-sonnet-5-5",
                        conversationId = null,
                        TokenUsage(6_000, 400, 4_000, 600, 90, webSearchRequests = 1, cacheWrite1hTokens = 400),
                        costUsd = 0.0175
                    ),
                    // A stopped call of a provider that was deleted since.
                    UsageEvent("u2", 9, UsagePurpose.TITLE, "gone", "x", conversationId = null, TokenUsage(), null),
                    UsageEvent("u3", 10, UsagePurpose.TASK, "p1", "x", conversationId = null, TokenUsage(7, 3), 0.5)
                ),
            modes =
                listOf(
                    ChatMode("o1", "Deep work", "mine", "m1", ReasoningEffort.HIGH, 0, createdAt = 3, updatedAt = 4),
                    ChatMode("o2", "My defaults", sortOrder = 1, createdAt = 5, updatedAt = 5)
                ),
            tasks =
                listOf(
                    testTask("t1").copy(
                        personaId = "mine",
                        modelRef = "m1",
                        effort = ReasoningEffort.HIGH,
                        withWeek = true,
                        inJournal = true,
                        run = TaskRun()
                    )
                )
        )

    private fun decode(text: String) = (BackupCodec.decode(text) as BackupResult.Ok).backup

    private fun error(text: String) = (BackupCodec.decode(text) as BackupResult.Failed).error

    @Test
    fun `round trip keeps everything except secrets`() {
        val text = BackupCodec.encode(sample)
        assertThat(text).doesNotContain("sk-test")
        assertThat(decode(text)).isEqualTo(sample)
        assertThat(decode(text).providers.single().toProvider())
            .isEqualTo(
                provider.copy(
                    hasApiKey = false,
                    headers = listOf(HeaderSpec("X-Title", "Cupcake"), HeaderSpec("X-Key", null, secret = true))
                )
            )
    }

    /**
     * If this fails, files people already have may no longer open. See [Backup]. `v1.json` is the file 0.1.0 wrote and
     * is never regenerated: fields may be added (with a default), but every field it has must keep its name and value.
     */
    @Test
    fun `version 1 files stay readable`() {
        val golden = File("src/test/resources/backup/v1.json").readText()
        assertThat(decode(golden)).isEqualTo(sample)
        val now = Json.parseToJsonElement(BackupCodec.encode(sample))
        assertContains(now, Json.parseToJsonElement(golden), "$")
    }

    /** The current format with every field in use. A missing file is written and the test fails, so review it. */
    @Test
    fun `the current format is stable`() {
        val golden = File("src/test/resources/backup/v1_current.json")
        val json = Json { prettyPrint = true }
        val now = json.parseToJsonElement(BackupCodec.encode(everydaySample))
        if (!golden.exists()) {
            golden.writeText(json.encodeToString(JsonElement.serializer(), now) + "\n")
            fail("Wrote ${golden.path}; review it and run again.")
        }
        assertThat(now).isEqualTo(json.parseToJsonElement(golden.readText()))
        assertThat(decode(golden.readText())).isEqualTo(everydaySample)
    }

    private fun assertContains(actual: JsonElement, expected: JsonElement, path: String) {
        when (expected) {
            is JsonObject -> {
                assertThat(actual).isInstanceOf(JsonObject::class.java)
                expected.forEach { (key, value) ->
                    val here = (actual as JsonObject)[key] ?: return fail("$path.$key is missing")
                    assertContains(here, value, "$path.$key")
                }
            }

            is JsonArray -> {
                assertThat((actual as JsonArray).size).isEqualTo(expected.size)
                expected.forEachIndexed { i, value -> assertContains(actual[i], value, "$path[$i]") }
            }

            else -> assertThat(actual).isEqualTo(expected)
        }
    }

    @Test
    fun `restoring never lets tools run without asking`() {
        val plan = BackupMerge.plan(toolSample, StoredData(personas = BuiltinPersonas.all(50)), NOW)
        assertThat(plan.add.threads.single().toolGrants).isEmpty()
        assertThat(plan.add.threads.single().toolsEnabled).isTrue()
        assertThat(plan.settings.toolPolicies)
            .containsExactly(
                CodingTools.READ_FILE,
                ToolPolicy.ASK,
                CodingTools.LIST_DIR,
                ToolPolicy.AUTO,
                CodingTools.RUN_SHELL,
                ToolPolicy.ASK,
                CodingTools.EDIT_FILE,
                ToolPolicy.OFF
            )
    }

    @Test
    fun `other files, newer versions and damage are told apart`() {
        assertThat(error("hello")).isEqualTo(BackupError.NOT_A_BACKUP)
        assertThat(error("")).isEqualTo(BackupError.NOT_A_BACKUP)
        assertThat(error("[]")).isEqualTo(BackupError.NOT_A_BACKUP)
        assertThat(error("""{"type":"personalagent.providers","version":1}""")).isEqualTo(BackupError.NOT_A_BACKUP)
        assertThat(error("""{"type":"personalagent.backup","version":2}""")).isEqualTo(BackupError.NEWER_VERSION)
        assertThat(error("""{"type":"personalagent.backup","version":1}""")).isEqualTo(BackupError.DAMAGED)
        assertThat(error(BackupCodec.encode(sample).dropLast(20))).isEqualTo(BackupError.NOT_A_BACKUP)
        // Fields added by a later 1.x app are ignored.
        assertThat(decode(BackupCodec.encode(sample).replaceFirst("{", "{\"new\":1,"))).isEqualTo(sample)
    }

    @Test
    fun `a new phone gets everything`() {
        val device = StoredData(personas = BuiltinPersonas.all(50))
        val plan = BackupMerge.plan(sample, device, NOW)
        assertThat(plan.add.providers.map { it.id }).containsExactly("p1")
        assertThat(plan.add.threads).isEqualTo(sample.threads)
        assertThat(plan.add.messages).isEqualTo(sample.messages)
        assertThat(plan.add.memories).isEqualTo(sample.memories)
        assertThat(plan.add.personas).containsExactly(custom)
        assertThat(plan.images).containsExactly("pic.jpg")
        assertThat(plan.settings.activeModelRef).isEqualTo("m1")
        assertThat(plan.settings.onboardingDone).isTrue()
    }

    @Test
    fun `restoring onto the same data adds nothing`() {
        val device =
            StoredData(
                listOf(provider),
                sample.models,
                BuiltinPersonas.all(50) + custom,
                sample.threads,
                sample.messages,
                // Forgotten and learned again: another id, the same statement.
                listOf(testMemory("other", "user likes TEA."))
            )
        val plan = BackupMerge.plan(sample, device, NOW)
        assertThat(plan.add).isEqualTo(StoredData())
        assertThat(plan.replacePersonas).isEmpty()
        assertThat(plan.images).isEmpty()
    }

    @Test
    fun `a model that exists under another id is reused`() {
        val device = StoredData(providers = listOf(provider), models = listOf(testModel(id = "here")))
        val plan = BackupMerge.plan(sample, device, NOW)
        assertThat(plan.add.models).isEmpty()
        assertThat(plan.add.threads.single().modelOverrideRef).isEqualTo("here")
        assertThat(plan.add.messages.map { it.modelRef }.toSet()).containsExactly("here")
        assertThat(plan.add.personas.single().preferredModelRef).isEqualTo("here")
        assertThat(plan.settings.recentModelRefs).containsExactly("here")
    }

    @Test
    fun `built-in personas are replaced only when they were not changed here`() {
        val builtins = BuiltinPersonas.all(50)
        val edited = builtins[0].copy(systemPrompt = "Mine", updatedAt = 99)
        val backup = sample.copy(personas = listOf(edited, builtins[1]))
        assertThat(
            BackupMerge.plan(backup, StoredData(personas = builtins), NOW).replacePersonas
        ).containsExactly(edited)
        val own = listOf(builtins[0].copy(greeting = "Hey")) + builtins.drop(1)
        assertThat(BackupMerge.plan(backup, StoredData(personas = own), NOW).replacePersonas).isEmpty()
        // A file cannot add another undeletable or default persona.
        val fake = sample.copy(personas = listOf(custom.copy(isBuiltin = true, isDefault = true)))
        assertThat(BackupMerge.plan(fake, StoredData(personas = builtins), NOW).add.personas).containsExactly(custom)
    }

    @Test
    fun `broken references are cleared and orphans are left out`() {
        val backup =
            sample.copy(
                providers = emptyList(),
                personas = emptyList(),
                messages =
                    listOf(
                        message("a", null, 0).copy(status = MessageStatus.STREAMING),
                        message("b", "gone", 1),
                        message("c", "a", 2).let { m ->
                            m.copy(
                                parts =
                                    listOf(
                                        MessagePart("x", "a", 0, PartType.IMAGE, localPath = "../../databases/evil.jpg")
                                    )
                            )
                        },
                        message("z", null, 0, thread = "no-such-thread")
                    ),
                memories =
                    listOf(
                        testMemory("k1", "One").copy(sourceMessageId = "gone", supersededById = "k1"),
                        testMemory("k2", "Key sk-test-1234567890abcdef"),
                        testMemory("k3", "  ")
                    )
            )
        val plan = BackupMerge.plan(backup, StoredData(), NOW)
        assertThat(plan.add.models).isEmpty()
        val thread = plan.add.threads.single()
        assertThat(thread.personaId to thread.modelOverrideRef).isEqualTo(null to null)
        assertThat(thread.activeLeafId to thread.memoryCursorMessageId).isEqualTo("c" to "c")
        assertThat(plan.add.messages.map { it.id }).containsExactly("a", "c").inOrder()
        assertThat(plan.add.messages[0].status).isEqualTo(MessageStatus.INTERRUPTED)
        assertThat(plan.add.messages[0].providerId to plan.add.messages[0].modelRef).isEqualTo(null to null)
        assertThat(plan.add.messages[1].parts.single().messageId).isEqualTo("c")
        assertThat(plan.images).containsExactly("evil.jpg")
        val memory: Memory = plan.add.memories.single()
        assertThat(listOf(memory.id, memory.sourceMessageId, memory.supersededById)).containsExactly("k1", null, null)
        assertThat(plan.settings.activeModelRef).isNull()
    }

    @Test
    fun `the prompt of a task in an older file is marked, and a summary needs its last message`() {
        val answered = listOf(message("a", null, 0), message("b", "a", 1), message("c", "b", 2))
        val run = sample.threads.single().copy(taskId = "news", summary = "Before.", summaryThroughId = "b")
        val plan = BackupMerge.plan(sample.copy(threads = listOf(run), messages = answered), StoredData(), NOW)
        assertThat(plan.add.messages.map { it.taskId }).containsExactly("news", null, null).inOrder()
        assertThat(plan.add.threads.single()).isEqualTo(run)

        val own = sample.copy(threads = listOf(run.copy(taskId = null)), messages = answered.take(1))
        val torn = BackupMerge.plan(own, StoredData(), NOW).add
        assertThat(torn.messages.single().taskId).isNull()
        assertThat(torn.threads.single().run { summary to summaryThroughId }).isEqualTo(null to null)
    }

    @Test
    fun `notes and reminders are restored, missed reminders say so, and local addresses stay off`() {
        val once = everydaySample.reminders[0].copy(repeat = null)
        val backup =
            everydaySample.copy(
                reminders =
                    everydaySample.reminders +
                        once.copy(id = "r2", dueAt = NOW - 1) +
                        once.copy(id = "r3", dueAt = 10, status = ReminderStatus.FIRED) +
                        once.copy(
                            id = "r4",
                            sourceConversationId = "gone",
                            sourceMessageId = "gone"
                        )
            )
        val plan = BackupMerge.plan(backup, StoredData(personas = BuiltinPersonas.all(50)), NOW)
        assertThat(plan.add.notes).isEqualTo(everydaySample.notes)
        assertThat(plan.add.reminders.map { it.id to it.status })
            .containsExactly(
                "r1" to ReminderStatus.PENDING,
                "r2" to ReminderStatus.MISSED,
                "r3" to ReminderStatus.FIRED,
                "r4" to ReminderStatus.PENDING
            ).inOrder()
        val unknown = plan.add.reminders.last()
        assertThat(unknown.sourceConversationId to unknown.sourceMessageId).isEqualTo(null to null)
        assertThat(plan.settings.webFetchLocalNetwork).isFalse()
        assertThat(plan.settings.webSearchMaxUses).isEqualTo(10)
        assertThat(plan.settings).isEqualTo(plan.settings.copy(checkIn = false, checkInAt = 1_290, quietTo = 480))

        // Restoring again adds nothing.
        val device = StoredData(notes = plan.add.notes, reminders = plan.add.reminders)
        val again = BackupMerge.plan(backup, device, NOW)
        assertThat(again.add.notes).isEmpty()
        assertThat(again.add.reminders).isEmpty()
    }

    @Test
    fun `modes are restored with what they will find here, and never changed`() {
        val (deep, defaults) = everydaySample.modes
        val backup =
            everydaySample.copy(
                modes =
                    everydaySample.modes +
                        deep.copy(name = "The same id again") +
                        deep.copy(id = "lost", personaId = "gone", modelRef = "gone") +
                        deep.copy(id = "blank", name = " ")
            )
        val device = StoredData(providers = listOf(provider), models = listOf(testModel(id = "here")))
        val plan = BackupMerge.plan(backup, device, NOW)
        assertThat(plan.add.modes)
            .containsExactly(
                deep.copy(modelRef = "here"),
                defaults,
                deep.copy(id = "lost", personaId = null, modelRef = null)
            ).inOrder()

        val changedHere = plan.add.modes.map { it.copy(name = "Mine", modelRef = null) }
        assertThat(BackupMerge.plan(backup, device.copy(modes = changedHere), NOW).add.modes).isEmpty()
    }

    @Test
    fun `tasks are restored paused, with what they will find here`() {
        val task = everydaySample.tasks.single()
        val long = task.copy(id = "long", name = "n".repeat(70), prompt = "p".repeat(5_000), modelRef = "gone")
        val backup =
            everydaySample.copy(
                tasks =
                    listOf(
                        task,
                        task.copy(name = "The same id again"),
                        long.copy(personaId = "gone"),
                        task.copy(id = "blank", prompt = " "),
                        task.copy(id = "nameless", name = ""),
                        task.copy(id = "later", schedule = "hourly 1 00:30"),
                        task.copy(id = "yearly", schedule = "yearly 02-29 08:00")
                    )
            )
        val device = StoredData(providers = listOf(provider), models = listOf(testModel(id = "here")))
        val tasks = BackupMerge.plan(backup, device, NOW).add.tasks
        assertThat(tasks)
            .containsExactly(
                task.copy(modelRef = "here", enabled = false),
                long.copy(
                    name = "n".repeat(60),
                    prompt = "p".repeat(4_000),
                    personaId = null,
                    modelRef = null,
                    enabled = false
                )
            ).inOrder()

        val runningHere = tasks.map { it.copy(enabled = true, run = TaskRun(since = 5)) }
        assertThat(BackupMerge.plan(backup, device.copy(tasks = runningHere), NOW).add.tasks).isEmpty()
    }

    @Test
    fun `where a task stands stays on this phone`() {
        val run = TaskRun(since = 5, lastChatId = "c1", lastResult = TaskResult.DONE)
        val ran = everydaySample.tasks.single().copy(run = run)
        val text = BackupCodec.encode(everydaySample.copy(tasks = listOf(ran)))
        assertThat(decode(text)).isEqualTo(everydaySample)
        assertThat(text).doesNotContain("lastChatId")

        val asked = everydaySample.settings.copy(checkInShownAt = 5, checkInUnanswered = 2)
        val settings = BackupCodec.encode(everydaySample.copy(settings = asked))
        assertThat(decode(settings)).isEqualTo(everydaySample)
        assertThat(settings).doesNotContain("checkInUnanswered")
    }

    @Test
    fun `a repeating reminder that came due moves on to its next date in the user's zone`() {
        // 1970-01-01, a Thursday, 00:16:40 in UTC.
        val zone = ZoneId.of("Asia/Shanghai")
        val due = everydaySample.reminders[0].copy(dueAt = NOW - 1, repeat = "weekly 4 08:30")
        val unknown = due.copy(id = "r2", repeat = "hourly 1 00:30")
        val fired = due.copy(id = "r3", status = ReminderStatus.CANCELLED)
        val backup = everydaySample.copy(reminders = listOf(due, unknown, fired))
        val reminders = BackupMerge.plan(backup, StoredData(), NOW, zone).add.reminders
        assertThat(reminders.map { it.status })
            .containsExactly(ReminderStatus.PENDING, ReminderStatus.MISSED, ReminderStatus.CANCELLED).inOrder()
        assertThat(Instant.ofEpochMilli(reminders[0].dueAt).toString()).isEqualTo("1970-01-01T00:30:00Z")
        assertThat(reminders.drop(1).map { it.dueAt }).containsExactly(NOW - 1, NOW - 1)
    }

    /** What 1.8.0 to 1.10.0 read of a call. Anything else in `purpose` makes them call the file damaged. */
    @Serializable
    private data class OldCall(val id: String, val purpose: OldPurpose)

    private enum class OldPurpose { CHAT, TITLE, MEMORY, TEST, SUMMARY }

    @Test
    fun `older versions read calls with a purpose they do not know`() {
        val usage = UsagePurpose.entries.map { everydaySample.usage[0].copy(id = it.name, purpose = it) }
        val text = BackupCodec.encode(everydaySample.copy(usage = usage))
        val old = Json { ignoreUnknownKeys = true }
        val calls = old.parseToJsonElement(text).jsonObject.getValue("usage")
        val read = old.decodeFromJsonElement(ListSerializer(OldCall.serializer()), calls)
        val later = UsagePurpose.entries.map { it.name } - OldPurpose.entries.map { it.name }.toSet()
        assertThat(later).containsAtLeast("TASK", "BRIEF")
        assertThat(read.filter { it.id != it.purpose.name })
            .containsExactlyElementsIn(later.map { OldCall(it, OldPurpose.CHAT) })
        assertThat(read).hasSize(UsagePurpose.entries.size)
        assertThat(decode(text).usage).isEqualTo(usage)
        // Files of those versions have no "kind"; calls they know are still written without one.
        assertThat(calls.jsonArray.count { "kind" in it.jsonObject }).isEqualTo(later.size)
    }

    @Test
    fun `a purpose of a later version is read as a chat, and a damaged list is reported`() {
        fun file(calls: String) =
            """{"type":"personalagent.backup","version":1,"exportedAt":"","appVersion":"","usage":$calls}"""
        fun call(purpose: String) = """[{"id":"u","at":1,$purpose"usage":{}}]"""
        fun purpose(text: String) = decode(file(call(text))).usage.single().purpose
        assertThat(purpose(""""purpose":"CHAT","kind":"DREAM",""")).isEqualTo(UsagePurpose.CHAT)
        assertThat(purpose(""""purpose":"DREAM",""")).isEqualTo(UsagePurpose.CHAT)
        assertThat(purpose("")).isEqualTo(UsagePurpose.CHAT)
        assertThat(purpose(""""purpose":"MEMORY",""")).isEqualTo(UsagePurpose.MEMORY)
        assertThat(error(file("{}"))).isEqualTo(BackupError.DAMAGED)
        assertThat(error(file("[1]"))).isEqualTo(BackupError.DAMAGED)
    }

    @Test
    fun `calls are restored once, without damaged ones and without chats`() {
        val good = everydaySample.usage.first()
        val negative = TokenUsage(-1)
        val backup =
            everydaySample.copy(
                usage =
                    everydaySample.usage +
                        good.copy(costUsd = 99.0) + // the same id again
                        good.copy(id = "chat", conversationId = "c1") +
                        good.copy(id = "early", at = -1) +
                        good.copy(id = "paid back", costUsd = -0.5) +
                        good.copy(id = "in", usage = negative) +
                        good.copy(id = "out", usage = TokenUsage(outputTokens = -1)) +
                        good.copy(id = "searches", usage = TokenUsage(webSearchRequests = -1))
            )
        val plan = BackupMerge.plan(backup, StoredData(), NOW)
        assertThat(plan.add.usage).isEqualTo(everydaySample.usage + good.copy(id = "chat"))
        assertThat(BackupMerge.plan(backup, StoredData(usage = plan.add.usage), NOW).add.usage).isEmpty()
    }
}
