package io.github.mirageyep.personalagent.feature.chat

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.ChatDrafts
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.ThreadSummarizer
import io.github.mirageyep.personalagent.domain.chat.TitleGenerator
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.memory.ChatMemory
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.memory.MemoryOp
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.feature.memory.RememberedKind
import io.github.mirageyep.personalagent.feature.switcher.ModelSwitcherViewModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import io.github.mirageyep.personalagent.testing.FakeAlarmScheduler
import io.github.mirageyep.personalagent.testing.FakeAttachmentStore
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.FakeShellRunner
import io.github.mirageyep.personalagent.testing.FakeTextFileReader
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemModes
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemTasks
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.MemVectors
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testMode
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import io.github.mirageyep.personalagent.testing.testTask
import io.github.mirageyep.personalagent.testing.testToolBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val conversations = MemConversations()
    private val settings = MemSettings(AppSettings(activeModelRef = "sonnet"))
    private val providers = MemProviders(testProvider())
    private val efforts =
        ModelCapabilities(reasoning = true, reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH))
    private val models =
        MemModels(
            testModel("sonnet", displayName = "Sonnet"),
            testModel("opus", modelId = "claude-opus-5-5", displayName = "Opus", capabilities = efforts)
        )
    private val personas = MemPersonas(BuiltinPersonas.all(0))
    private val modes = MemModes()
    private val gateway = FakeLlmGateway()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val store = FakeAttachmentStore()
    private val memories = MemMemories()
    private val scheduler = FakeMemoryScheduler()

    private fun TestScope.coordinator(): GenerationCoordinator {
        var next = 0
        val ids = IdGenerator { "id${next++}" }
        val vectors = MemoryVectors(MemVectors(), memories, settings, providers, MemCatalog(), gateway, ids, this)
        return GenerationCoordinator(
            conversations,
            settings,
            MemProfile(),
            MemUsage(),
            TargetResolver(providers, models, personas, settings),
            gateway,
            TitleGenerator(gateway, conversations, UtilityModel(providers, models, settings, MemCatalog())),
            ThreadSummarizer(gateway, UtilityModel(providers, models, settings, MemCatalog()), MemProfile()),
            store,
            ChatMemory(memories, conversations, personas, settings, scheduler, vectors, Clock { currentTime }),
            testToolBox(FakeShellRunner(), ids, Clock { currentTime }),
            FakeNotifier(),
            StartupGate().apply { open() },
            Clock { currentTime },
            ids,
            this
        )
    }

    private fun TestScope.chat(id: String, c: GenerationCoordinator, focus: String? = null) = ChatViewModel(
        id,
        focus,
        conversations,
        providers,
        models,
        personas,
        modes,
        settings,
        c,
        ThreadActions(conversations, c, store, this),
        store,
        FakeTextFileReader(),
        memories,
        MemoryManager(memories, conversations, scheduler, { currentTime }, { "e${memories.events.value.size}" }),
        testToolBox(FakeShellRunner(), { "t" }, { currentTime }),
        MemReminders(),
        RemindersManager(
            MemReminders(),
            FakeAlarmScheduler(),
            FakeNotifier(),
            conversations,
            MemProfile(),
            { currentTime },
            { "r" }
        ),
        MemTasks(testTask("news").copy(name = "Morning news")),
        FakeNotifier(),
        ChatDrafts(),
        dispatcher
    )

    private fun switcher(id: String?) = ModelSwitcherViewModel(id, providers, models, personas, conversations, settings)

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    @Test
    fun `idle, streaming, complete`() = runTest(dispatcher) {
        gateway.reply = {
            delay(200)
            emit(StreamEvent.TextDelta("Hel"))
            delay(200)
            emit(StreamEvent.TextDelta("lo"))
            emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 10, outputTokens = 2)))
        }
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)
        vm.state.test {
            assertThat(awaitItem().loading).isTrue()
            val waiting = awaitUntil { it.generating }
            assertThat(waiting.messages.map { it.text }).containsExactly("Hi", "").inOrder()
            assertThat(waiting.modelName).isEqualTo("Sonnet")
            val partial = awaitUntil { it.messages.last().text.isNotEmpty() }
            assertThat(partial.messages.last().text).isEqualTo("Hel")
            assertThat(partial.generating).isTrue()
            val done = awaitUntil { !it.generating }
            assertThat(done.messages.last().text).isEqualTo("Hello")
            assertThat(done.messages.last().status).isEqualTo(MessageStatus.COMPLETE)
            assertThat(done.messages.last().modelName).isEqualTo("Sonnet")
            assertThat(awaitUntil { it.title == "A short title" }.generating).isFalse()

            vm.send("Again")
            val second = awaitUntil { it.messages.size == 4 && !it.generating && it.messages.last().text == "Hello" }
            assertThat(second.messages[2].text).isEqualTo("Again")

            conversations.deleteConversation(id)
            assertThat(awaitUntil { it.missing }.messages).isEmpty()
        }
    }

    @Test
    fun `stop then retry`() = runTest(dispatcher) {
        gateway.reply = {
            delay(60_000)
        }
        val c = coordinator()
        val vm = chat(c.startConversation("Hi"), c)
        vm.state.test {
            awaitUntil { it.generating }
            vm.stop()
            val stopped = awaitUntil { !it.generating && it.messages.last().status == MessageStatus.CANCELLED }
            gateway.reply = {
                emit(StreamEvent.TextDelta("ok"))
                emit(StreamEvent.Completed(StopReason.END_TURN, null))
            }
            vm.retry(stopped.messages.last().id)
            val retried = awaitUntil {
                it.messages.lastOrNull()?.status == MessageStatus.COMPLETE &&
                    it.messages.size == 2
            }
            assertThat(retried.messages.last().text).isEqualTo("ok")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a thread override changes this thread only, choosing a default clears it`() = runTest(dispatcher) {
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)
        val sheet = switcher(id)
        vm.state.test {
            awaitUntil { !it.loading && !it.generating }
            sheet.select("opus", forThread = true)
            awaitUntil { it.modelName == "Opus" }
            assertThat(settings.settings.value.activeModelRef).isEqualTo("sonnet")
            assertThat(settings.settings.value.recentModelRefs).containsExactly("opus")
            sheet.setEffort(ReasoningEffort.HIGH, forThread = true)

            vm.send("Again")
            awaitUntil { it.messages.size == 4 && !it.generating }
            val (target, request) = gateway.streamed.last()
            assertThat(target.model.id).isEqualTo("opus")
            assertThat(request.reasoningEffort).isEqualTo(ReasoningEffort.HIGH)
            assertThat(settings.settings.value.defaultEffort).isNull()

            sheet.select("sonnet", forThread = false)
            awaitUntil { it.modelName == "Sonnet" }
            assertThat(conversations.getConversation(id)!!.modelOverrideRef).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a mode sets persona, model and level of the chat, and no setting`() = runTest(dispatcher) {
        val coach = BuiltinPersonas.COACH_ID
        modes.saveModes(listOf(testMode("deep", coach, "opus", ReasoningEffort.HIGH), testMode("mine", sortOrder = 1)))
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)

        suspend fun target() =
            conversations.getConversation(id)!!.let { Triple(it.personaId, it.modelOverrideRef, it.effortOverride) }

        fun ChatUiState.current() = modes.filter { it.current }.map { it.id }
        vm.state.test {
            assertThat(awaitUntil { !it.loading && !it.generating }.current()).containsExactly("mine")
            val before = settings.settings.value
            vm.setMode("deep")
            val deep = awaitUntil { it.modelName == "Opus" }
            assertThat(deep.persona?.id).isEqualTo(coach)
            assertThat(deep.current()).containsExactly("deep")
            assertThat(target()).isEqualTo(Triple(coach, "opus", ReasoningEffort.HIGH))

            // What it leaves empty follows the defaults, but the persona is today's: a later default changes nothing.
            vm.setMode("mine")
            assertThat(awaitUntil { it.modelName == "Sonnet" }.current()).containsExactly("mine")
            assertThat(target()).isEqualTo(Triple(BuiltinPersonas.COMPANION_ID, null, null))
            assertThat(settings.settings.value).isEqualTo(before)
            settings.update { it.copy(defaultPersonaId = coach) }
            val later = awaitUntil { it.current().isEmpty() }
            assertThat(later.persona?.id).isEqualTo(BuiltinPersonas.COMPANION_ID)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `switcher shows thread and default choices apart`() = runTest(dispatcher) {
        val id = coordinator().startConversation("Hi")
        conversations.updateConversation(id) { it.copy(modelOverrideRef = "opus") }
        switcher(id).state.test {
            val s: SwitcherUiState = awaitUntil { it.thread != null }
            assertThat(s.thread!!.ref).isEqualTo("opus")
            assertThat(s.thread.efforts).hasSize(2)
            assertThat(s.default.ref).isEqualTo("sonnet")
            assertThat(s.default.efforts).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
        switcher(null).state.test {
            assertThat(awaitUntil { !it.loading }.thread).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a chat shows only a level its model takes, and no levels while reasoning is off`() = runTest(dispatcher) {
        val id = coordinator().startConversation("Hi")
        conversations.updateConversation(id) {
            it.copy(modelOverrideRef = "opus", effortOverride = ReasoningEffort.MAX)
        }
        switcher(id).state.test {
            assertThat(awaitUntil { it.thread != null }.thread!!.effort).isNull()

            conversations.updateConversation(id) { it.copy(effortOverride = ReasoningEffort.HIGH) }
            assertThat(awaitUntil { it.thread?.effort != null }.thread!!.effort).isEqualTo(ReasoningEffort.HIGH)

            // The model's page keeps the levels when reasoning is switched off.
            models.saveModels(listOf(models.getModel("opus")!!.copy(capabilities = efforts.copy(reasoning = false))))
            assertThat(awaitUntil { it.thread!!.efforts.isEmpty() }.thread!!.effort).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `variants carry their position and a search result opens its own branch`() = runTest(dispatcher) {
        val c = coordinator()
        val id = c.startConversation("Hi")
        chat(id, c).state.test {
            awaitUntil { !it.loading && !it.generating }
            val first = conversations.messagesOf(id).last().id
            c.retry(id, first)
            val second = awaitUntil { it.messages.last().variants.count == 2 && !it.generating }.messages.last()
            assertThat(second.variants).isEqualTo(Variants(index = 1, count = 2, previousId = first, nextId = null))
            assertThat(second.details!!.providerName).isEqualTo("Anthropic")

            chat(id, c, focus = first)
            val focused = awaitUntil { it.messages.last().id == first }.messages.last()
            assertThat(focused.variants.nextId).isEqualTo(second.id)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `what a task sent says so, also when the task is gone`() = runTest(dispatcher) {
        val c = coordinator()
        val id = c.startConversation("Find good news.", taskId = "news")
        c.awaitReply(id)
        c.send(id, "Thanks")
        c.awaitReply(id)
        chat(id, c).state.test {
            val shown = awaitUntil { it.messages.size == 4 && it.messages.first().taskName != null }.messages
            assertThat(shown.map { it.taskId to it.taskName })
                .containsExactly("news" to "Morning news", null to null, null to null, null to null).inOrder()
        }
        val other = c.startConversation("Find good news.", taskId = "gone")
        c.awaitReply(other)
        chat(other, c).state.test {
            val first = awaitUntil { it.messages.isNotEmpty() }.messages.first()
            assertThat(first.taskId to first.taskName).isEqualTo("gone" to null)
        }
    }

    @Test
    fun `picked images are sent with the message`() = runTest(dispatcher) {
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)
        vm.state.test {
            awaitUntil { !it.loading && !it.generating }
            vm.addImages(listOf("content://a/1", "content://a/bad", "content://a/2"))
            val picked = awaitUntil { it.draftImages.loading == 0 && it.draftImages.images.isNotEmpty() }.draftImages
            assertThat(picked.images.map { it.file }).containsExactly("/files/1.jpg", "/files/2.jpg").inOrder()
            assertThat(picked.failed).isTrue()
            vm.removeImage("1.jpg")
            awaitUntil { it.draftImages.images.size == 1 }
            vm.send("")
            val sent = awaitUntil { it.messages.size == 4 && !it.generating }
            assertThat(sent.draftImages.images).isEmpty()
            assertThat(sent.messages[2].images.map { it.path }).containsExactly("2.jpg")
            assertThat(store.deleted).containsExactly("1.jpg")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `what was learned and used shows on the reply, until it changes again`() = runTest(dispatcher) {
        memories.saveMemory(testMemory("k", "User likes tea"))
        val c = coordinator()
        val id = c.startConversation("Tea in Berlin?")
        val vm = chat(id, c)
        val manager =
            MemoryManager(memories, conversations, scheduler, {
                currentTime
            }, { "x${memories.events.value.size}${memories.rows.value.size}" })
        vm.state.test {
            val done = awaitUntil { !it.loading && !it.generating && it.messages.size == 2 }
            assertThat(done.messages[1].usedMemories.map { it.content }).containsExactly("User likes tea")
            assertThat(done.messages[0].usedMemories).isEmpty()
            val question = done.messages[0].id
            manager.apply(
                listOf(
                    MemoryOp.Add(MemoryType.FACT, "User lives in Berlin", 3, evidence = question),
                    MemoryOp.Delete("k")
                ),
                MemoryReviewMode.AUTO,
                id
            )
            val learned = awaitUntil { it.messages.last().remembered.size == 2 }.messages.last()
            assertThat(learned.remembered.map { it.kind to it.content })
                .containsExactly(
                    RememberedKind.NEW to "User lives in Berlin",
                    RememberedKind.FORGOTTEN to "User likes tea"
                )
            vm.undoMemory(learned.remembered.first { it.kind == RememberedKind.FORGOTTEN }.eventId)
            awaitUntil { it.messages.last().remembered.size == 1 }
            vm.undoMemory(learned.remembered.first { it.kind == RememberedKind.NEW }.eventId)
            awaitUntil { it.messages.last().remembered.isEmpty() }
            assertThat(memories.active.map { it.id }).containsExactly("k")

            vm.remember(question, "User visits Berlin", MemoryType.EVENT)
            awaitUntil { s -> s.messages.last().remembered.any { it.content == "User visits Berlin" } }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `persona and incognito can be changed inside a thread`() = runTest(dispatcher) {
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)
        vm.state.test {
            val start = awaitUntil { !it.loading && !it.generating }
            assertThat(start.persona?.id).isEqualTo(BuiltinPersonas.COMPANION_ID)
            vm.setPersona(BuiltinPersonas.COACH_ID)
            vm.setIncognito(true)
            awaitUntil { it.incognito && it.persona?.id == BuiltinPersonas.COACH_ID }
            c.send(id, "Again")
            awaitUntil { !it.generating && it.messages.size == 4 }
            assertThat(gateway.streamed.last().second.system).contains("You are Coach")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `text that could not be sent comes back`() = runTest(dispatcher) {
        val go = CompletableDeferred<Unit>()
        gateway.reply = { go.await() }
        val c = coordinator()
        val id = c.startConversation("Hi")
        val vm = chat(id, c)
        vm.state.test {
            awaitUntil { it.generating }
            vm.send("Good night")
            assertThat(awaitUntil { it.unsent != null }.unsent).isEqualTo("Good night")
            vm.takeUnsent()
            awaitUntil { it.unsent == null }
            go.complete(Unit)
            awaitUntil { !it.generating }
            cancelAndIgnoreRemainingEvents()
        }
    }
}
