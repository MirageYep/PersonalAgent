package io.github.mirageyep.personalagent.data.db

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.data.db.dao.USAGE_SUMS
import io.github.mirageyep.personalagent.data.db.dao.likeContains
import io.github.mirageyep.personalagent.data.db.entity.MemoryEmbeddingEntity
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.data.repository.ConversationRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.LifeMapRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.MemoryRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModeRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModelRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.NoteRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.PersonaRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ReminderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.TaskRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.UsageRepositoryImpl
import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.memory.LifePage
import io.github.mirageyep.personalagent.domain.memory.LifeSentence
import io.github.mirageyep.personalagent.domain.memory.LifeTopic
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.HeaderSpec
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.usage.UsageDays
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import io.github.mirageyep.personalagent.testing.countUsage
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testTask
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class DatabaseTest {
    private lateinit var db: AppDatabase
    private val clock = Clock { 5_000L }

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = db.close()

    private fun provider(id: String = "p1") = Provider(
        id = id,
        name = "Anthropic",
        presetId = "anthropic",
        apiFormat = ApiFormat.ANTHROPIC_MESSAGES,
        baseUrl = "https://api.anthropic.com",
        authScheme = AuthScheme.X_API_KEY,
        authHeaderName = null,
        headers = listOf(HeaderSpec("X-Plain", "v"), HeaderSpec("X-Secret", "sk-test-hidden", secret = true)),
        options = ProviderOptions(anthropicVersion = "2023-06-01"),
        extraBody = null,
        enabled = true,
        sortOrder = 0,
        hasApiKey = false,
        lastTest = null,
        createdAt = 1,
        updatedAt = 1
    )

    private fun model(id: String = "m1", providerId: String = "p1", modelId: String = "claude-sonnet-5-5") =
        ModelConfig(
            id = id,
            providerId = providerId,
            modelId = modelId,
            displayName = "Claude Sonnet 5.5",
            capabilities =
                ModelCapabilities(
                    vision = true,
                    reasoning = true,
                    reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.MAX),
                    temperature = false
                ),
            contextWindow = 1_000_000,
            maxOutputTokens = 128_000,
            pricing = ModelPricing(2.0, 10.0, 0.1, null),
            defaults = GenerationDefaults(),
            favorite = false,
            enabled = true,
            source = ModelSource.PRESET,
            sortOrder = 0,
            createdAt = 1,
            updatedAt = 1
        )

    private fun conversation(id: String = "c1", title: String? = "Weekend plans") = Conversation(
        id = id,
        title = title,
        titleSource = TitleSource.AUTO,
        personaId = null,
        modelOverrideRef = null,
        effortOverride = null,
        activeLeafId = null,
        pinned = false,
        archived = false,
        incognito = false,
        memoryCursorMessageId = null,
        createdAt = 1,
        updatedAt = 1,
        lastMessageAt = null
    )

    private fun message(
        id: String,
        parent: String?,
        text: String,
        seq: Int,
        status: MessageStatus = MessageStatus.COMPLETE,
        conversationId: String = "c1"
    ) = Message(
        id = id,
        conversationId = conversationId,
        parentId = parent,
        seq = seq,
        role = if (seq % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
        status = status,
        createdAt = 10L + seq,
        usage = if (seq % 2 == 1) TokenUsage(inputTokens = 12, outputTokens = 34) else null,
        memoryIdsUsed = if (seq == 1) listOf("mem1", "mem2") else emptyList(),
        parts = listOf(MessagePart("$id-0", id, 0, PartType.TEXT, text = text))
    )

    @Test
    fun `provider round-trips and secret header values are never stored`() = runTest {
        db.providerDao().upsert(provider().toEntity())
        val row = db.providerDao().get("p1")!!
        assertThat(row.headersJson).doesNotContain("sk-test-hidden")
        assertThat(row.headersJson).contains("X-Secret")
        assertThat(row.optionsJson).contains("2023-06-01")
    }

    @Test
    fun `models round-trip and are unique per provider`() = runTest {
        db.providerDao().upsert(provider().toEntity())
        val repo = ModelRepositoryImpl(db.modelDao(), clock)
        repo.saveModels(listOf(model()))
        assertThat(repo.getModel("m1")).isEqualTo(model())
        assertThat(repo.findModel("p1", "claude-sonnet-5-5")?.id).isEqualTo("m1")
        // @Upsert turns the unique (provider_id, model_id) violation into an update of the missing id "m2": no new row.
        db.modelDao().upsertAll(listOf(model(id = "m2").toEntity()))
        assertThat(db.modelDao().get("m2")).isNull()
        assertThat(repo.observeModels("p1").first()).hasSize(1)
    }

    @Test
    fun `deleting a provider cascades to its models and nulls message references`() = runTest {
        db.providerDao().upsert(provider().toEntity())
        db.modelDao().upsertAll(listOf(model().toEntity()))
        val conversations = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        conversations.saveConversation(conversation())
        conversations.saveMessage(
            message(
                "u1",
                null,
                "hi",
                0
            ).copy(providerId = "p1", modelRef = "m1", modelIdSnapshot = "claude-sonnet-5-5")
        )

        db.providerDao().delete("p1")

        assertThat(db.modelDao().get("m1")).isNull()
        val kept = conversations.observeMessages("c1").first().single()
        assertThat(kept.providerId).isNull()
        assertThat(kept.modelRef).isNull()
        assertThat(kept.modelIdSnapshot).isEqualTo("claude-sonnet-5-5")
    }

    @Test
    fun `messages keep parts, usage and memory ids, and deletes cascade down the branch`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        repo.saveMessage(message("u1", null, "hello", 0))
        repo.saveMessage(message("a1", "u1", "hi there", 1))
        repo.saveMessage(message("u2", "a1", "more", 2))

        val loaded = repo.observeMessages("c1").first()
        assertThat(loaded.map { it.id }).containsExactly("u1", "a1", "u2").inOrder()
        assertThat(loaded[1].usage).isEqualTo(TokenUsage(inputTokens = 12, outputTokens = 34))
        assertThat(loaded[1].memoryIdsUsed).containsExactly("mem1", "mem2").inOrder()
        assertThat(loaded[1].parts.single().text).isEqualTo("hi there")
        assertThat(repo.nextSeq("c1")).isEqualTo(3)

        // Re-saving replaces the parts instead of duplicating them.
        repo.saveMessage(message("a1", "u1", "hi again", 1))
        assertThat(repo.observeMessages("c1").first()[1].parts.map { it.text }).containsExactly("hi again")

        repo.deleteMessage("a1")
        assertThat(repo.observeMessages("c1").first().map { it.id }).containsExactly("u1")
        assertThat(db.messageDao().get("u2")).isNull()

        repo.deleteConversation("c1")
        assertThat(db.messageDao().get("u1")).isNull()
    }

    @Test
    fun `search matches titles and message text and treats wildcards literally`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation("c1", "Weekend plans"))
        repo.saveConversation(conversation("c2", "Budget"))
        repo.saveConversation(conversation("c3", "Other"))
        repo.saveMessage(message("m2", null, "save 50% each month", 0, conversationId = "c2"))
        repo.saveMessage(message("m3", null, "save 50 dollars", 0, conversationId = "c3"))

        assertThat(repo.search("weekend").map { it.id }).containsExactly("c1")
        assertThat(repo.search("50%").map { it.id }).containsExactly("c2")
        assertThat(repo.search("50_").map { it.id }).isEmpty()
        assertThat(repo.search("  ")).isEmpty()
    }

    @Test
    fun `message search, previews and image paths`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation("c1", "Weekend plans").copy(activeLeafId = "a2"))
        repo.saveConversation(conversation("c2", null).copy(activeLeafId = "b1", archived = true))
        repo.saveMessage(message("a1", null, "Long RUN on Sunday", 0))
        repo.saveMessage(message("a2", "a1", "", 1, status = MessageStatus.ERROR))
        val picture = MessagePart("b1-1", "b1", 1, PartType.IMAGE, localPath = "pic.jpg")
        val b1 = message("b1", null, "a run\nand a run again", 2, conversationId = "c2")
        repo.saveMessage(b1.copy(parts = b1.parts + picture))

        val hits = repo.searchMessages("run")
        assertThat(hits.map { it.messageId }).containsExactly("b1", "a1").inOrder() // newest first, one per message
        assertThat(hits[0].archived).isTrue()
        assertThat(hits[0].conversationTitle).isNull()
        assertThat(hits[1].conversationTitle).isEqualTo("Weekend plans")
        assertThat(repo.searchMessages("run", limit = 1)).hasSize(1)
        assertThat(repo.searchMessages(" ")).isEmpty()
        assertThat(repo.searchMessages("r_n")).isEmpty()

        // The failed reply has no text, so the question is shown.
        assertThat(repo.observePreviews().first())
            .containsExactly("c1", "Long RUN on Sunday", "c2", "a run\nand a run again")
        assertThat(repo.attachmentPaths("c1")).isEmpty()
        assertThat(repo.attachmentPaths("c2")).containsExactly("pic.jpg")
        assertThat(repo.attachmentPaths()).containsExactly("pic.jpg")
    }

    @Test
    fun `like pattern escapes wildcards and backslashes`() {
        assertThat(likeContains("a%b_c\\d")).isEqualTo("%a\\%b\\_c\\\\d%")
    }

    @Test
    fun `interrupted replies are marked after process death`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        repo.saveMessage(message("u1", null, "q", 0))
        repo.saveMessage(message("a1", "u1", "partial", 1, status = MessageStatus.STREAMING))
        assertThat(repo.markInterrupted(createdBefore = 0)).isEqualTo(0) // started by this process
        assertThat(repo.markInterrupted(createdBefore = Long.MAX_VALUE)).isEqualTo(1)
        assertThat(repo.observeMessages("c1").first().map { it.status })
            .containsExactly(MessageStatus.COMPLETE, MessageStatus.INTERRUPTED)
            .inOrder()
    }

    @Test
    fun `conversation list puts pinned first and hides archived`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation("old").copy(lastMessageAt = 100))
        repo.saveConversation(conversation("new").copy(lastMessageAt = 200))
        repo.saveConversation(conversation("pinned").copy(lastMessageAt = 50, pinned = true))
        repo.saveConversation(conversation("gone").copy(archived = true))
        assertThat(
            repo.observeConversations().first().map {
                it.id
            }
        ).containsExactly("pinned", "new", "old").inOrder()
        assertThat(repo.observeConversations(archived = true).first().map { it.id }).containsExactly("gone")
    }

    @Test
    fun `built-in personas are seeded once and user edits survive reseeding`() = runTest {
        val repo = PersonaRepositoryImpl(db.personaDao(), clock)
        repo.ensureBuiltins()
        val seeded = repo.observePersonas().first()
        assertThat(seeded.map { it.id })
            .containsExactly(
                BuiltinPersonas.COMPANION_ID,
                BuiltinPersonas.ASSISTANT_ID,
                BuiltinPersonas.COACH_ID,
                BuiltinPersonas.JOURNAL_ID,
                BuiltinPersonas.CODER_ID
            )
            .inOrder()
        assertThat(seeded.single { it.isDefault }.id).isEqualTo(BuiltinPersonas.COMPANION_ID)

        val companion = repo.getPersona(BuiltinPersonas.COMPANION_ID)!!
        repo.savePersona(companion.copy(systemPrompt = "Be brief."))
        repo.ensureBuiltins()
        assertThat(repo.getPersona(BuiltinPersonas.COMPANION_ID)!!.systemPrompt).isEqualTo("Be brief.")

        repo.resetBuiltin(BuiltinPersonas.COMPANION_ID)
        assertThat(repo.getPersona(BuiltinPersonas.COMPANION_ID)!!.systemPrompt).isEqualTo(companion.systemPrompt)
    }

    @Test
    fun `tasks are kept in the order they were made, with where they stand`() = runTest {
        val repo = TaskRepositoryImpl(db.taskDao())
        val news = testTask("news")
        val ran =
            testTask("week").copy(
                schedule = "monthly 31 18:00",
                effort = ReasoningEffort.LOW,
                withWeek = true,
                enabled = false,
                createdAt = 2,
                run =
                    TaskRun(
                        since = 5,
                        attempt = 2,
                        retryAt = 9,
                        lastDay = LocalDate.of(2026, 12, 31),
                        failures = 1,
                        lastAt = 5,
                        lastResult = TaskResult.REFUSED,
                        lastChatId = "c1",
                        lastCostUsd = 0.25
                    )
            )
        repo.saveTask(ran)
        repo.saveTask(news)
        assertThat(repo.observeTasks().first()).containsExactly(news, ran).inOrder()
        assertThat(repo.getTask("week")!!.recurrence).isEqualTo(Recurrence.Monthly(31, LocalTime.of(18, 0)))

        repo.saveTask(ran.copy(run = TaskRun()))
        assertThat(repo.getTask("week")!!.run).isEqualTo(TaskRun())
        repo.deleteTask("week")
        assertThat(repo.observeTasks().first()).containsExactly(news)
    }

    @Test
    fun `a chat remembers the task that started it, and a reminder when it comes back`() = runTest {
        val chats = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        // There is no such task: a deleted one leaves its chats.
        chats.saveConversation(testConversation("c1", 5).copy(taskId = "news"))
        assertThat(chats.getConversation("c1")!!.taskId).isEqualTo("news")

        val reminders = ReminderRepositoryImpl(db.reminderDao())
        val reminder =
            Reminder("r1", "Water the plants", 5, "UTC", createdAt = 1, updatedAt = 1, repeat = "weekly 6 09:00")
        reminders.save(reminder)
        assertThat(reminders.get("r1")).isEqualTo(reminder)
    }

    @Test
    fun `the user's own messages of a time, as far as memory may use them`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        PersonaRepositoryImpl(db.personaDao(), clock).ensureBuiltins()
        val forgetful = BuiltinPersonas.all(0).first { it.id == BuiltinPersonas.CODER_ID }.copy(usesMemory = false)
        db.personaDao().upsert(forgetful.toEntity())

        /** [said] are the user's messages and when they came, each followed by a reply. */
        suspend fun chat(id: String, vararg said: Pair<String, Long>, change: (Conversation) -> Conversation = { it }) {
            repo.saveConversation(change(testConversation(id, 1)))
            var parent: String? = null
            said.forEachIndexed { i, (text, at) ->
                for ((n, role) in listOf(MessageRole.USER, MessageRole.ASSISTANT).withIndex()) {
                    val message = "$id-$i-$n"
                    repo.saveMessage(
                        Message(
                            message,
                            id,
                            parent,
                            seq = 2 * i + n,
                            role,
                            MessageStatus.COMPLETE,
                            createdAt = at,
                            parts = listOf(MessagePart("$message-p", message, 0, PartType.TEXT, text = text)),
                            taskId = "t".takeIf { id == "task" && i == 0 && n == 0 }
                        )
                    )
                    parent = message
                }
            }
            repo.updateConversation(id) { it.copy(activeLeafId = parent) }
        }
        chat("talk", "long ago" to 5, "first" to 10, "second" to 30)
        chat("incognito", "secret" to 20) { it.copy(incognito = true) }
        chat("code", "no memory" to 20) { it.copy(personaId = BuiltinPersonas.CODER_ID) }
        chat("coach", "with memory" to 25) { it.copy(personaId = BuiltinPersonas.COACH_ID, archived = true) }
        chat("task", "the prompt" to 22, "an answer" to 40) { it.copy(taskId = "t") }
        // The user wrote "second" anew, which made another branch.
        val anew = "talk-anew"
        repo.saveMessage(
            Message(
                anew,
                "talk",
                "talk-1-1",
                seq = 6,
                MessageRole.USER,
                MessageStatus.COMPLETE,
                createdAt = 35,
                parts =
                    listOf(
                        MessagePart("f", anew, 0, PartType.FILE, text = "a file", fileName = "a.txt"),
                        MessagePart("t", anew, 1, PartType.TEXT, text = "second, better")
                    )
            )
        )
        repo.updateConversation("talk") { it.copy(activeLeafId = anew) }

        val written = repo.writtenSince(10)
        assertThat(written.map { it.text })
            .containsExactly("first", "with memory", "second, better", "an answer").inOrder()
        assertThat(written.last().run { conversationId to at }).isEqualTo("task" to 40L)
        assertThat(repo.writtenSince(41)).isEmpty()

        // Search finds the reply to a task and what the user said there, but not the prompt.
        // (Replies here repeat what was said.)
        assertThat(repo.searchMessages("the prompt").map { it.messageId }).containsExactly("task-0-1")
        assertThat(repo.searchMessages("an answer").map { it.messageId })
            .containsExactly("task-1-0", "task-1-1")

        // For the check-in every chat counts, but still not what a task asked.
        assertThat(listOf(4L, 22L, 24L, 39L, 99L).map { repo.lastWrittenAt(it) })
            .containsExactly(null, 20L, 20L, 35L, 40L).inOrder()
    }

    @Test
    fun `chats of a task go to the archive unless they are pinned or the user answered`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        suspend fun chat(id: String, task: String? = "t1", pinned: Boolean = false, vararg roles: MessageRole) {
            repo.saveConversation(testConversation(id, 1).copy(taskId = task, pinned = pinned))
            roles.forEachIndexed { i, role ->
                repo.saveMessage(
                    Message(
                        "$id-$i",
                        id,
                        if (i ==
                            0
                        ) {
                            null
                        } else {
                            "$id-${i - 1}"
                        },
                        i,
                        role,
                        MessageStatus.COMPLETE,
                        createdAt = 1,
                        taskId = task.takeIf { i == 0 }
                    )
                )
            }
        }
        val run = arrayOf(MessageRole.USER, MessageRole.ASSISTANT)
        chat("newest", roles = run)
        chat("unread", roles = run)
        chat("empty")
        chat("pinned", pinned = true, roles = run)
        chat("answered", roles = run + run)
        chat("other task", task = "t2", roles = run)
        chat("own", task = null, roles = run)
        repo.archiveUnanswered("t1", keep = "newest")
        assertThat(repo.observeConversations(archived = true).first().map { it.id }).containsExactly("unread", "empty")
    }

    @Test
    fun `modes keep the user's order and outlive their persona and model`() = runTest {
        db.providerDao().upsert(provider().toEntity())
        db.modelDao().upsertAll(listOf(model().toEntity()))
        PersonaRepositoryImpl(db.personaDao(), clock).ensureBuiltins()
        val repo = ModeRepositoryImpl(db.modeDao())
        val deep =
            ChatMode(
                "deep",
                "Deep",
                BuiltinPersonas.COACH_ID,
                "m1",
                ReasoningEffort.HIGH,
                1,
                createdAt = 1,
                updatedAt = 1
            )
        val quick = ChatMode("quick", "Quick", sortOrder = 0, createdAt = 3, updatedAt = 3)
        val later = ChatMode("later", "Quick", sortOrder = 1, createdAt = 2, updatedAt = 2)
        repo.saveModes(listOf(later, deep, quick))
        assertThat(repo.observeModes().first()).containsExactly(quick, deep, later).inOrder()

        db.personaDao().delete(BuiltinPersonas.COACH_ID)
        db.providerDao().delete("p1") // and its models
        assertThat(repo.getMode("deep")).isEqualTo(deep.copy(personaId = null, modelRef = null))

        repo.deleteMode("quick")
        assertThat(repo.observeModes().first().map { it.id }).containsExactly("deep", "later").inOrder()
    }

    @Test
    fun `a row saved after its persona and model were deleted gets the defaults`() = runTest {
        db.providerDao().upsert(provider().toEntity())
        db.modelDao().upsertAll(listOf(model().toEntity()))
        PersonaRepositoryImpl(db.personaDao(), clock).ensureBuiltins()
        val personas = PersonaRepositoryImpl(db.personaDao(), clock)
        val chats = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        val tasks = TaskRepositoryImpl(db.taskDao())
        val modes = ModeRepositoryImpl(db.modeDao())
        val task = testTask("news").copy(personaId = BuiltinPersonas.COACH_ID, modelRef = "m1")
        val mode =
            ChatMode("deep", "Deep", BuiltinPersonas.COACH_ID, "m1", sortOrder = 0, createdAt = 1, updatedAt = 1)
        val chat = conversation("c1").copy(personaId = BuiltinPersonas.COACH_ID, modelOverrideRef = "m1")
        val gardener = checkNotNull(personas.getPersona(BuiltinPersonas.COACH_ID)).copy(id = "own", isBuiltin = false)
        personas.savePersona(gardener.copy(preferredModelRef = "m1"))
        assertThat(personas.getPersona("own")?.preferredModelRef).isEqualTo("m1")
        tasks.saveTask(task)
        modes.saveModes(listOf(mode))
        assertThat(tasks.getTask("news")).isEqualTo(task)
        assertThat(modes.getMode("deep")).isEqualTo(mode)

        db.personaDao().delete(BuiltinPersonas.COACH_ID)
        db.providerDao().delete("p1") // and its models
        // As an editor does that was open meanwhile.
        tasks.saveTask(task.copy(name = "Morning news"))
        modes.saveModes(listOf(mode.copy(name = "Deeper")))
        assertThat(tasks.getTask("news"))
            .isEqualTo(task.copy(name = "Morning news", personaId = null, modelRef = null))
        assertThat(modes.getMode("deep")).isEqualTo(mode.copy(name = "Deeper", personaId = null, modelRef = null))
        personas.savePersona(gardener.copy(name = "Gardener", preferredModelRef = "m1"))
        assertThat(personas.getPersona("own")).isEqualTo(gardener.copy(name = "Gardener", preferredModelRef = null))
        // As a task does that has waited for its turn.
        chats.saveConversation(chat)
        assertThat(chats.getConversation("c1")).isEqualTo(chat.copy(personaId = null, modelOverrideRef = null))
    }

    @Test
    fun `memories filter by status, keep their audit trail, and search literally`() = runTest {
        val repo = MemoryRepositoryImpl(db.memoryDao())
        fun mem(id: String, content: String, status: MemoryStatus) = Memory(
            id,
            content,
            MemoryType.FACT,
            9,
            status,
            source = MemorySource.USER,
            createdAt = 1,
            updatedAt = 1
        )
        repo.saveMemory(mem("a", "Prefers tea over coffee", MemoryStatus.ACTIVE))
        repo.saveMemory(mem("b", "Runs 5% faster with music", MemoryStatus.PENDING))

        assertThat(repo.observeMemories().first().map { it.id }).containsExactly("a")
        assertThat(repo.getMemory("a")!!.importance).isEqualTo(5)
        assertThat(repo.search("5%").map { it.id }).containsExactly("b")

        repo.addEvent(
            MemoryEvent(
                "e1",
                "a",
                MemoryAction.CREATED,
                null,
                "Prefers tea over coffee",
                null,
                2
            )
        )
        assertThat(repo.eventsFor("a")).hasSize(1)
        repo.deleteMemory("a")
        assertThat(repo.eventsFor("a")).isEmpty()
    }

    @Test
    fun `the Life map loses what it says from a deleted memory`() = runTest {
        val repo = MemoryRepositoryImpl(db.memoryDao())
        val map = LifeMapRepositoryImpl(db.lifeMapDao())
        for (id in listOf("a", "b")) repo.saveMemory(testMemory(id, "User likes $id"))
        val both = LifeSentence("You like both.", listOf("a", "b"))
        val one = LifeSentence("You like \"b\".", listOf("b"))
        val page = LifePage(LifeTopic.EVERYDAY, listOf(both, one), "Haiku", 5)
        map.replace(listOf(page))
        assertThat(map.observe().first()).containsExactly(page)
        repo.deleteMemory("a")
        assertThat(map.observe().first()).containsExactly(page.copy(sentences = listOf(one)))
        repo.deleteAll()
        assertThat(map.observe().first()).isEmpty()
    }

    @Test
    fun `a memory with links to what is gone is saved without them`() = runTest {
        val repo = MemoryRepositoryImpl(db.memoryDao())
        val lost = testMemory("a", "User likes tea")
            .copy(sourceConversationId = "gone", sourceMessageId = "gone", supersededById = "gone")
        repo.saveMemory(lost)
        val plain = lost.copy(sourceConversationId = null, sourceMessageId = null, supersededById = null)
        assertThat(repo.getMemory("a")).isEqualTo(plain)
        repo.saveMemory(testMemory("b", "User likes green tea"))
        repo.saveMemory(plain.copy(supersededById = "b"))
        assertThat(repo.getMemory("a")!!.supersededById).isEqualTo("b")
    }

    /** SQLite follows links only 1,000 levels deep when it deletes a row, but SET NULL stops at the first. */
    @Test
    fun `a long chain of replaced memories can be deleted at both ends, and vectors go with their memory`() = runTest {
        val dao = db.memoryDao()
        val repo = MemoryRepositoryImpl(dao)
        db.withTransaction {
            for (i in 0 until 1_500) {
                val next = if (i == 0) null else "m${i - 1}"
                repo.saveMemory(testMemory("m$i", "Memory $i").copy(supersededById = next))
            }
        }
        dao.saveEmbeddings(listOf("m0", "m1").map { MemoryEmbeddingEntity(it, "s", 1, byteArrayOf(1)) })
        repo.deleteMemory("m0")
        repo.deleteMemory("m1499")
        assertThat(repo.getMemory("m1")!!.supersededById).isNull()
        assertThat(repo.getMemory("m2")!!.supersededById).isEqualTo("m1")
        assertThat(dao.embeddings("s").map { it.memoryId }).containsExactly("m1")
        repo.deleteAll()
        assertThat(dao.embeddings("s")).isEmpty()
    }

    @Test
    fun `memory events follow the conversation, uses are counted, and cursors move to the newest message`() = runTest {
        val repo = MemoryRepositoryImpl(db.memoryDao())
        val conversations = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        conversations.saveConversation(conversation("c1"))
        conversations.saveConversation(conversation("c2"))
        conversations.saveMessage(message("m1", null, "Hi", 0))
        conversations.saveMessage(message("m2", "m1", "Hello", 1))
        listOf("a", "b").forEach { repo.saveMemory(testMemory(it, "Memory $it")) }
        fun event(id: String, memory: String, conversation: String?, at: Long) =
            MemoryEvent(id, memory, MemoryAction.CREATED, null, "Memory $memory", conversation, at)
        repo.addEvent(event("e2", "b", "c1", 5))
        repo.addEvent(event("e1", "a", "c1", 5)) // same moment: insertion order counts
        repo.addEvent(event("e3", "a", "c2", 1))
        repo.addEvent(event("e4", "a", null, 1))
        assertThat(repo.observeEvents("c1").first().map { it.id }).containsExactly("e2", "e1").inOrder()

        repo.markUsed(listOf("a"), 9)
        assertThat(repo.getMemory("a")!!.let { it.useCount to it.lastUsedAt }).isEqualTo(1 to 9L)
        assertThat(repo.getMemory("b")!!.useCount).isEqualTo(0)

        conversations.markAllLearned()
        assertThat(conversations.getConversation("c1")!!.memoryCursorMessageId).isEqualTo("m2")
        assertThat(conversations.getConversation("c2")!!.memoryCursorMessageId).isNull()

        // Forgetting the thread keeps the memory, without its source.
        repo.saveMemory(testMemory("a", "Memory a").copy(sourceConversationId = "c1", sourceMessageId = "m1"))
        conversations.deleteConversation("c1")
        assertThat(repo.getMemory("a")!!.let { it.sourceConversationId to it.sourceMessageId }).isEqualTo(null to null)
    }

    private fun note(id: String, title: String, body: String, updatedAt: Long, conversation: String? = null) =
        Note(id, title, body, conversation, null, createdAt = 1, updatedAt = updatedAt)

    @Test
    fun `notes are newest first and search title and text literally, Chinese included`() = runTest {
        val notes = NoteRepositoryImpl(db.noteDao())
        notes.save(note("n1", "Boiler", "Serviced in October", updatedAt = 1))
        notes.save(note("n2", "Budget", "Save 50% each month", updatedAt = 3))
        notes.save(note("n3", "菜谱", "番茄炒蛋：先炒蛋", updatedAt = 2))
        notes.save(note("n4", "Path", "C:\\temp\\x_y", updatedAt = 4))

        assertThat(notes.observeNotes().first().map { it.id }).containsExactly("n4", "n2", "n3", "n1").inOrder()
        assertThat(notes.observeNotes("boiler").first().map { it.id }).containsExactly("n1")
        assertThat(notes.observeNotes("  ").first()).hasSize(4)
        assertThat(notes.search("october", 10).map { it.id }).containsExactly("n1")
        assertThat(notes.search("炒蛋", 10).map { it.id }).containsExactly("n3")
        assertThat(notes.search("菜", 10).map { it.id }).containsExactly("n3")
        assertThat(notes.search("50%", 10).map { it.id }).containsExactly("n2")
        assertThat(notes.search("5_", 10)).isEmpty()
        assertThat(notes.search("\\temp", 10).map { it.id }).containsExactly("n4")
        assertThat(notes.search("x_y", 10).map { it.id }).containsExactly("n4")
        assertThat(notes.search("", 2).map { it.id }).containsExactly("n4", "n2").inOrder()
        assertThat(notes.newest(1).map { it.id }).containsExactly("n4")
    }

    @Test
    fun `deleting a note returns it, and deleting its chat keeps it`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        val notes = NoteRepositoryImpl(db.noteDao())
        notes.save(note("n1", "Boiler", "Serviced", updatedAt = 1, conversation = "c1"))
        notes.save(note("n2", "Other", "Text", updatedAt = 2))

        repo.deleteConversation("c1")
        assertThat(notes.get("n1")!!.sourceConversationId).isNull()
        assertThat(notes.delete("n2")!!.title).isEqualTo("Other")
        assertThat(notes.delete("n2")).isNull()
        assertThat(notes.observeNotes().first().map { it.id }).containsExactly("n1")
    }

    @Test
    fun `reminders are listed by status and due time, per chat, and counted`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        val reminders = ReminderRepositoryImpl(db.reminderDao())
        fun reminder(id: String, due: Long, status: ReminderStatus, chat: String? = null) =
            Reminder(id, "Text $id", due, "UTC", status, chat, null, createdAt = 1, updatedAt = 1)
        reminders.save(reminder("late", 300, ReminderStatus.PENDING, "c1"))
        reminders.save(reminder("soon", 100, ReminderStatus.PENDING))
        reminders.save(reminder("missed", 50, ReminderStatus.MISSED, "c1"))
        reminders.save(reminder("done", 10, ReminderStatus.FIRED))

        assertThat(reminders.withStatus(ReminderStatus.PENDING).map { it.id }).containsExactly("soon", "late").inOrder()
        assertThat(reminders.count(ReminderStatus.PENDING)).isEqualTo(2)
        assertThat(
            reminders.observeReminders(setOf(ReminderStatus.PENDING, ReminderStatus.MISSED)).first().map { it.id }
        ).containsExactly("missed", "soon", "late").inOrder()
        assertThat(reminders.observeForConversation("c1").first().map { it.id }).containsExactly("missed", "late")

        reminders.save(reminders.get("soon")!!.copy(status = ReminderStatus.CANCELLED, updatedAt = 2))
        assertThat(reminders.count(ReminderStatus.PENDING)).isEqualTo(1)
        repo.deleteConversation("c1")
        assertThat(reminders.get("late")!!.sourceConversationId).isNull()
    }

    @Test
    fun `web search counts and citations are stored with the message`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        val reply =
            message("a1", null, "Sunny [1]", 1).copy(
                usage = TokenUsage(inputTokens = 12, outputTokens = 34, webSearchRequests = 2),
                parts = listOf(MessagePart("a1-0", "a1", 0, PartType.TEXT, text = "Sunny", citationsJson = "[]"))
            )
        repo.saveMessage(reply)
        val loaded = repo.observeMessages("c1").first().single()
        assertThat(loaded.usage!!.webSearchRequests).isEqualTo(2)
        assertThat(loaded.parts.single().citationsJson).isEqualTo("[]")
    }

    @Test
    fun `one-hour cache writes are stored with the message and the usage event`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        repo.saveConversation(conversation())
        val usage =
            TokenUsage(inputTokens = 3_640, outputTokens = 120, cacheWriteTokens = 600, cacheWrite1hTokens = 400)
        repo.saveMessage(message("a1", null, "Hi", 1).copy(usage = usage))
        assertThat(repo.observeMessages("c1").first().single().usage).isEqualTo(usage)
        val event = UsageEvent("u1", 1, UsagePurpose.CHAT, null, null, "c1", usage, 0.01).toEntity()
        assertThat(event.cacheWrite1hTokens).isEqualTo(400)
        db.usageDao().insert(event)
        assertThat(db.usageDao().page(0, 10, 0, "", 10).single().toDomain().usage).isEqualTo(usage)
    }

    private fun event(id: String, at: String, usage: TokenUsage = TokenUsage(), cost: Double? = null) = UsageEvent(
        id,
        Instant.parse(at).toEpochMilli(),
        UsagePurpose.CHAT,
        "p1",
        "claude-haiku-5-5",
        null,
        usage,
        cost
    )

    @Test
    fun `calls are added up by local day, across a change of the clock`() = runTest {
        val berlin = ZoneId.of("Europe/Berlin")
        val repo = UsageRepositoryImpl(db.usageDao())
        assertThat(repo.observeFirst().first()).isNull()
        assertThat(repo.observeSums(emptyList()).first()).isEmpty()
        db.providerDao().upsert(provider().toEntity())
        ModelRepositoryImpl(db.modelDao(), clock).saveModels(
            listOf(
                model(modelId = "claude-haiku-5-5")
                    .copy(pricing = ModelPricing(0.1, 0.5, longPrompt = LongPromptPrice(100_000, 5.0, 5.0)))
            )
        )
        val events =
            listOf(
                event("a", "2027-02-28T22:59:59Z", TokenUsage(1, 1)),
                event("b", "2027-02-28T23:00:00Z", TokenUsage(100_000, 1), 0.25),
                event("c", "2027-03-28T00:30:00Z", TokenUsage(100_001, 2, cacheReadTokens = 5)),
                event("d", "2027-03-28T21:59:59Z", TokenUsage(100_001, 3, webSearchRequests = 1)),
                event("e", "2027-03-28T21:59:59Z"),
                event("f", "2027-03-28T22:00:00Z", TokenUsage(outputTokens = 4)),
                event("g", "2027-03-31T22:00:00Z", TokenUsage(1, 1))
            )
        events.forEach { repo.record(it) }
        assertThat(repo.observeFirst().first()).isEqualTo(events.first().at)
        val days = UsageDays.of(UsageRange.MONTH, Instant.parse("2027-03-30T12:00:00Z").toEpochMilli(), berlin, null)

        fun sum(day: Int, recorded: Boolean, long: Boolean, calls: Int, silent: Int, cost: Double, tokens: TokenSums) =
            UsageSum(
                LocalDate.of(2027, 3, day),
                UsagePurpose.CHAT,
                "p1",
                "claude-haiku-5-5",
                recorded,
                long,
                calls,
                silent,
                cost,
                tokens
            )
        assertThat(repo.observeSums(days.stretches).first()).containsExactly(
            sum(1, true, false, 1, 0, 0.25, TokenSums(100_000, 1)),
            // The 28th has two stretches: its first call is before the clocks change.
            sum(28, false, true, 1, 0, 0.0, TokenSums(100_001, 2, cacheRead = 5)),
            sum(28, false, true, 1, 0, 0.0, TokenSums(100_001, 3, searches = 1)),
            sum(28, false, false, 1, 1, 0.0, TokenSums()),
            sum(29, false, false, 1, 0, 0.0, TokenSums(output = 4))
        )

        // Pages hold every call once, also those of the same moment.
        val from = events.first().at
        val until = events.last().at
        val pages = ArrayList<List<UsageEvent>>()
        while (true) {
            val next = repo.page(from, until, pages.lastOrNull()?.last(), limit = 2)
            if (next.isEmpty()) break
            pages += next
        }
        assertThat(pages.map { it.size }).containsExactly(2, 2, 2).inOrder()
        assertThat(pages.flatten()).containsExactlyElementsIn(events.dropLast(1)).inOrder()
    }

    @Test
    fun `100,000 calls over three years add up to the same as counted one by one, through the index`() = runTest {
        val berlin = ZoneId.of("Europe/Berlin")
        val random = Random(9)
        val start = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli()
        val end = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
        db.providerDao().upsert(provider().toEntity())
        ModelRepositoryImpl(db.modelDao(), clock).saveModels(
            listOf(
                model(modelId = "haiku")
                    .copy(pricing = ModelPricing(0.1, 0.5, longPrompt = LongPromptPrice(100_000, 5.0, 5.0)))
            )
        )
        val events =
            List(100_000) { i ->
                UsageEvent(
                    id = "e$i",
                    at = random.nextLong(start, end),
                    purpose = UsagePurpose.entries.random(random),
                    providerId = "p1",
                    modelIdSnapshot = if (random.nextBoolean()) "haiku" else "sonnet",
                    conversationId = null,
                    usage = TokenUsage(
                        listOf(null, 500, 100_000, 100_001).random(random),
                        listOf(null, 9).random(random)
                    ),
                    // Quarters add up exactly, in any order.
                    costUsd = listOf(null, 0.25).random(random)
                )
            }
        val sql = db.openHelper.writableDatabase
        sql.beginTransaction()
        val insert =
            sql.compileStatement(
                "INSERT INTO usage_events (id, at, purpose, provider_id, model_id_snapshot, in_tokens, out_tokens, " +
                    "cost_usd) VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
            )
        for (e in events) {
            insert.clearBindings()
            insert.bindString(1, e.id)
            insert.bindLong(2, e.at)
            insert.bindString(3, e.purpose.name)
            insert.bindString(4, e.providerId!!)
            insert.bindString(5, e.modelIdSnapshot!!)
            e.usage.inputTokens?.let { insert.bindLong(6, it.toLong()) }
            e.usage.outputTokens?.let { insert.bindLong(7, it.toLong()) }
            e.costUsd?.let { insert.bindDouble(8, it) }
            insert.executeInsert()
        }
        sql.setTransactionSuccessful()
        sql.endTransaction()

        val days = UsageDays.of(UsageRange.ALL, end, berlin, start)
        val sums = UsageRepositoryImpl(db.usageDao()).observeSums(days.stretches).first()
        // A day in two stretches comes twice; together they are the count.
        val merged =
            sums.groupBy { it.copy(calls = 0, silent = 0, costUsd = 0.0, tokens = TokenSums()) }.map { (key, parts) ->
                key.copy(
                    calls = parts.sumOf { it.calls },
                    silent = parts.sumOf { it.silent },
                    costUsd = parts.sumOf { it.costUsd },
                    tokens = parts.map { it.tokens }.reduce(TokenSums::plus)
                )
            }
        val counted =
            countUsage(
                events,
                { Instant.ofEpochMilli(it).atZone(berlin).toLocalDate() },
                { e -> 100_000.takeIf { e.modelIdSnapshot == "haiku" } }
            )
        assertThat(merged.toSet()).isEqualTo(counted.toSet())
        assertThat(merged.sumOf { it.calls }).isEqualTo(100_000)

        val plan =
            db.query("EXPLAIN QUERY PLAN $USAGE_SUMS", arrayOf<Any?>(0L, start, end)).use { c ->
                generateSequence {
                    if (c.moveToNext()) c.getString(c.getColumnIndexOrThrow("detail")) else null
                }.toList()
            }
        assertThat(plan.any { "index_usage_events_at" in it }).isTrue()
        assertThat(plan.any { "index_models_provider_id_model_id" in it }).isTrue()
    }

    @Test
    fun `a day of the past - what the user wrote and still sees, longest first`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        PersonaRepositoryImpl(db.personaDao()) { 0 }
            .savePersona(BuiltinPersonas.all(0).first().copy(id = "quiet", usesMemory = false))
        suspend fun message(id: String, chat: String, parent: String?, at: Long, text: String, taskId: String? = null) =
            repo.saveMessage(
                Message(
                    id,
                    chat,
                    parent,
                    repo.nextSeq(chat),
                    MessageRole.USER,
                    MessageStatus.COMPLETE,
                    createdAt = at,
                    parts = listOf(MessagePart("$id-p", id, 0, PartType.TEXT, text)),
                    taskId = taskId
                )
            )
        val plain = testConversation("a", 1)
        val chats =
            listOf(
                plain,
                plain.copy(id = "archived", archived = true),
                plain.copy(id = "incognito", incognito = true),
                plain.copy(id = "terminal", toolsEnabled = true),
                plain.copy(id = "quiet", personaId = "quiet")
            )
        for (c in chats) {
            repo.saveConversation(c)
            message("${c.id}-1", c.id, null, 15, "from " + c.id)
            repo.updateConversation(c.id) { it.copy(activeLeafId = "${c.id}-1") }
        }
        // An older version, a prompt of a task, and one after the day.
        message("old", "a", null, 12, "an older and much longer version")
        message("task", "a", "a-1", 16, "a prompt that nobody wrote", taskId = "t")
        message("next", "a", "task", 20, "the day after")
        repo.updateConversation("a") { it.copy(activeLeafId = "next") }

        assertThat(repo.writtenBetween(10, 20).map { it.messageId }).containsExactly("archived-1", "a-1").inOrder()
        assertThat(repo.writtenBetween(20, 30).map { it.text }).containsExactly("the day after")
        assertThat(repo.writtenBetween(30, 40)).isEmpty()
        assertThat(repo.oldestMessageAt()).isEqualTo(12)

        // However many messages there are, only those of the day are read.
        val plan =
            db.openHelper.readableDatabase.query(
                "EXPLAIN QUERY PLAN SELECT m.id FROM messages m " +
                    "CROSS JOIN conversations c ON c.id = m.conversation_id " +
                    "WHERE m.created_at >= 10 AND m.created_at < 20 AND m.role = 'USER' AND m.task_id IS NULL"
            ).use { c -> generateSequence { if (c.moveToNext()) c.getString(3) else null }.toList() }
        assertThat(plan.first()).contains("index_messages_created_at")
    }

    /** SQLite follows links between rows only 1,000 levels deep, and every message links to the one before it. */
    private suspend fun longChat(repo: ConversationRepositoryImpl, id: String) {
        repo.saveConversation(testConversation(id, 1))
        for (i in 0 until 1_200) {
            repo.saveMessage(
                Message(
                    "$id-$i",
                    id,
                    if (i == 0) null else "$id-${i - 1}",
                    i,
                    if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                    MessageStatus.COMPLETE,
                    createdAt = i.toLong(),
                    parts = listOf(MessagePart("$id-$i-p", "$id-$i", 0, PartType.TEXT, "text"))
                )
            )
        }
    }

    @Test
    fun `a very long chat can be deleted, from one message on or as a whole`() = runTest {
        val repo = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())
        longChat(repo, "long")
        longChat(repo, "other")
        repo.deleteMessage("long-10")
        assertThat(
            repo.observeMessages("long").first().map {
                it.id
            }
        ).containsExactlyElementsIn((0 until 10).map { "long-$it" })
        assertThat(repo.observeMessages("other").first()).hasSize(1_200)
        assertThat(repo.observeMessages("other").first().count { it.parentId == null }).isEqualTo(1)

        repo.deleteConversation("other")
        assertThat(repo.getConversation("other")).isNull()
        assertThat(repo.observeMessages("other").first()).isEmpty()
        assertThat(repo.observeMessages("long").first()).hasSize(10)
        val parts = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM message_parts")
        assertThat(
            parts.use {
                it.moveToFirst()
                it.getInt(0)
            }
        ).isEqualTo(10)
    }
}
