package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.memory.ChatMemory
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.testing.FakeAttachmentStore
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.FakeNotifier
import io.github.mirageyep.personalagent.testing.FakeShellRunner
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.MemVectors
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import io.github.mirageyep.personalagent.testing.testToolBox
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Virtual-time tests: the clock follows the test scheduler. */
@OptIn(ExperimentalCoroutinesApi::class)
class GenerationCoordinatorTest {
    private val conversations = MemConversations()
    private val usage = MemUsage()
    private val gateway = FakeLlmGateway()
    private val settings = MemSettings(AppSettings(activeModelRef = "m1"))
    private val providers = MemProviders(testProvider())
    private val models = MemModels(testModel())
    private var catalog = MemCatalog()

    private val store = FakeAttachmentStore()
    private val memories = MemMemories()
    private val scheduler = FakeMemoryScheduler()
    private val shell = FakeShellRunner()

    private fun TestScope.coordinator(): GenerationCoordinator {
        val clock = Clock { currentTime }
        var next = 0
        val ids = IdGenerator { "id${next++}" }
        val personas = MemPersonas(BuiltinPersonas.all(0))
        val vectors = MemoryVectors(MemVectors(), memories, settings, providers, catalog, gateway, ids, this)
        return GenerationCoordinator(
            conversations,
            settings,
            MemProfile(),
            usage,
            TargetResolver(providers, models, personas, settings),
            gateway,
            TitleGenerator(gateway, conversations, UtilityModel(providers, models, settings, catalog)),
            ThreadSummarizer(gateway, UtilityModel(providers, models, settings, catalog), MemProfile()),
            store,
            ChatMemory(memories, conversations, personas, settings, scheduler, vectors, Clock { currentTime }),
            testToolBox(shell, ids, clock),
            FakeNotifier(),
            StartupGate().apply { open() },
            clock,
            ids,
            this
        )
    }

    private fun assistant(id: String): Message = conversations.messagesOf(id).last { it.role == MessageRole.ASSISTANT }

    @Test
    fun `a first message creates the thread, answers, records usage and names it`() = runTest {
        gateway.reply = {
            emit(StreamEvent.Started("r", "claude"))
            delay(2_000)
            emit(StreamEvent.ThinkingDelta("Let me "))
            emit(StreamEvent.ThinkingDelta("think"))
            emit(StreamEvent.ThinkingComplete("sig", ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "m", "{}")))
            delay(1_000)
            emit(StreamEvent.TextDelta("Sure"))
            emit(StreamEvent.TextDelta(", done."))
            emit(StreamEvent.UsageUpdate(TokenUsage(inputTokens = 1_000_000)))
            emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(outputTokens = 100_000)))
        }
        val c = coordinator()
        val id = c.startConversation("  Move my long run to Sunday?  ")
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("Move my long run to Sunday?")
        assertThat(c.live.value.getValue(id).status).isEqualTo(MessageStatus.STREAMING)
        advanceUntilIdle()

        val reply = assistant(id)
        assertThat(reply.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(reply.parts.map { it.type to it.text })
            .containsExactly(PartType.THINKING to "Let me think", PartType.TEXT to "Sure, done.").inOrder()
        assertThat(reply.parts.first().signature).isEqualTo("sig")
        assertThat(reply.ttftMs).isEqualTo(3_000)
        assertThat(reply.durationMs).isEqualTo(3_000)
        assertThat(reply.costUsd).isWithin(1e-9).of(3.0) // 1M in at $2, 0.1M out at $10
        assertThat(reply.modelIdSnapshot).isEqualTo("claude-sonnet-5-5")
        assertThat(reply.personaIdSnapshot).isEqualTo(BuiltinPersonas.COMPANION_ID)
        assertThat(c.live.value.getValue(id)).isEqualTo(reply)

        val conversation = conversations.getConversation(id)!!
        assertThat(conversation.activeLeafId).isEqualTo(reply.id)
        assertThat(conversation.totalInTokens).isEqualTo(1_000_000)
        assertThat(conversation.totalCostUsd).isWithin(1e-9).of(3.0)
        assertThat(conversation.title).isEqualTo("A short title")
        assertThat(usage.events.single().purpose).isEqualTo(UsagePurpose.CHAT)
        assertThat(usage.events.single().conversationId).isEqualTo(id)
    }

    @Test
    fun `files go to the model before the text, stay out of the text and come back with an edit`() = runTest {
        val c = coordinator()
        val file = TextFile("plan.md", "text/markdown", "# Week 12\nLong run 18 km\n")
        val id = c.startConversation("Check this", files = listOf(file))
        advanceUntilIdle()
        val sent = gateway.streamed.last().second.messages.first().parts.filterIsInstance<LlmPart.Text>().single()
        assertThat(sent.text).endsWith("<file name=\"plan.md\">\n# Week 12\nLong run 18 km\n</file>\nCheck this")
        val question = conversations.messagesOf(id).first { it.role == MessageRole.USER }
        assertThat(question.text()).isEqualTo("Check this")
        assertThat(question.files()).containsExactly(file)

        assertThat(c.edit(id, question.id, "Shorter, please")).isTrue()
        advanceUntilIdle()
        val edited = conversations.messagesOf(id).last { it.role == MessageRole.USER }
        assertThat(edited.files()).containsExactly(file)
        assertThat(gateway.streamed.last().second.messages.first().parts.filterIsInstance<LlmPart.Text>().single().text)
            .contains("</file>\nShorter, please")
    }

    @Test
    fun `a file alone is enough to start, and names the thread`() = runTest {
        gateway.completion = null // no title from the model
        val c = coordinator()
        val id = c.startConversation("", files = listOf(TextFile("notes.txt", "text/plain", "milk")))
        advanceUntilIdle()
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("notes.txt")
        assertThat(gateway.streamed).hasSize(1)
    }

    @Test
    fun `choices made on Home belong to the new thread`() = runTest {
        val c = coordinator()
        val id = c.startConversation("hi", modelRef = "m1", effort = ReasoningEffort.HIGH, toolsEnabled = true)
        val thread = conversations.getConversation(id)!!
        assertThat(listOf(thread.modelOverrideRef, thread.effortOverride, thread.toolsEnabled))
            .containsExactly("m1", ReasoningEffort.HIGH, true).inOrder()
        val plain = conversations.getConversation(c.startConversation("hi"))!!
        assertThat(listOf(plain.modelOverrideRef, plain.effortOverride, plain.toolsEnabled))
            .containsExactly(null, null, false).inOrder()
    }

    @Test
    fun `live text updates every 50 ms and the database every 300 ms`() = runTest {
        gateway.reply = {
            repeat(100) {
                emit(StreamEvent.TextDelta("x"))
                delay(10)
            }
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceTimeBy(101)
        assertThat(c.live.value.getValue(id).text().length).isIn(5..11)
        assertThat(assistant(id).text()).isEmpty() // nothing written yet
        advanceTimeBy(250)
        assertThat(assistant(id).text()).isNotEmpty()
        assertThat(assistant(id).status).isEqualTo(MessageStatus.STREAMING)
        advanceUntilIdle()
        assertThat(assistant(id).text()).hasLength(100)
        // Placeholder, three throttled writes in one second, and the final one.
        assertThat(conversations.saves.count { it.role == MessageRole.ASSISTANT }).isEqualTo(5)
    }

    @Test
    fun `the system prompt is identical across turns and history grows by appending`() = runTest {
        val c = coordinator()
        val id = c.startConversation("one")
        advanceUntilIdle()
        delay(3_600_000)
        assertThat(c.send(id, "two")).isTrue()
        advanceUntilIdle()
        val (first, second) = gateway.streamed.map { it.second }
        assertThat(second.system).isEqualTo(first.system)
        assertThat(second.messages.take(1)).isEqualTo(first.messages)
        assertThat(second.messages.map { it.role })
            .containsExactly(LlmRole.USER, LlmRole.ASSISTANT, LlmRole.USER).inOrder()
        assertThat(second.replayThinking).isFalse()
        assertThat(gateway.completed).hasSize(1) // only the first exchange is titled
    }

    @Test
    fun `a Gemini chat without tools sends its thoughts back, other formats leave them out`() = runTest {
        val c = coordinator()
        for (format in ApiFormat.entries) {
            providers.saveProvider(testProvider().copy(apiFormat = format, baseUrl = "http://10.0.2.2:8787"))
            val replay = { json: String -> ProviderReplay(format, "claude-sonnet-5-5", json) }
            gateway.reply = {
                emit(StreamEvent.ThinkingDelta("Plan"))
                emit(StreamEvent.ThinkingComplete(null, replay("{\"step\":1}")))
                emit(StreamEvent.TextDelta("Sure."))
                emit(StreamEvent.TextBlockEnd(emptyList(), replay("{\"step\":2}")))
                emit(StreamEvent.Completed(StopReason.END_TURN, null))
            }
            val id = c.startConversation("one")
            advanceUntilIdle()
            c.send(id, "two")
            advanceUntilIdle()
            val request = gateway.streamed.last().second
            assertThat(request.messages.map { it.role })
                .containsExactly(LlmRole.USER, LlmRole.ASSISTANT, LlmRole.USER).inOrder()
            val text = LlmPart.Text("Sure.", replay("{\"step\":2}"))
            val gemini = format == ApiFormat.GEMINI_INTERACTIONS
            assertWithMessage("$format").that(request.replayThinking).isEqualTo(gemini)
            assertWithMessage("$format").that(request.messages[1].parts)
                .isEqualTo(
                    if (gemini) {
                        listOf(LlmPart.Thinking("Plan", null, replay("{\"step\":1}")), text)
                    } else {
                        listOf(text)
                    }
                )
            assertWithMessage("$format").that(request.tools).isEmpty()
        }
    }

    @Test
    fun `stop keeps the partial text and a new message waits for the save`() = runTest {
        gateway.reply = {
            emit(StreamEvent.TextDelta("Partial"))
            awaitCancellation()
        }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceTimeBy(500)
        assertThat(c.send(id, "too early")).isFalse()
        assertThat(conversations.messagesOf(id)).hasSize(2)

        c.stop(id)
        gateway.reply = { emit(StreamEvent.Completed(StopReason.END_TURN, null)) }
        assertThat(c.send(id, "next")).isTrue()
        advanceUntilIdle()
        val stopped = conversations.messagesOf(id)[1]
        assertThat(stopped.status).isEqualTo(MessageStatus.CANCELLED)
        assertThat(stopped.text()).isEqualTo("Partial")
        assertThat(conversations.messagesOf(id)).hasSize(4)
        assertThat(c.live.value.getValue(id).id).isEqualTo(assistant(id).id)
        c.stop("unknown") // no-op
    }

    @Test
    fun `a call without token counts is recorded without a cost, and a refused one is not`() = runTest {
        // Stopped before the usage came: the provider still charges for it.
        gateway.reply = {
            emit(StreamEvent.Started("r", "claude"))
            emit(StreamEvent.TextDelta("Partial"))
            awaitCancellation()
        }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceTimeBy(500)
        c.stop(id)
        advanceUntilIdle()
        val event = usage.events.single()
        assertThat(event.usage to event.costUsd).isEqualTo(TokenUsage() to null)
        assertThat(event.modelIdSnapshot).isEqualTo("claude-sonnet-5-5")
        val stopped = assistant(id)
        assertThat(stopped.usage to stopped.costUsd).isEqualTo(null to null)
        assertThat(conversations.getConversation(id)!!.totalCostUsd).isEqualTo(0.0)

        // Refused before anything came back: no call to count.
        gateway.reply = { throw LlmError.RateLimited(ErrorDetails(429), null) }
        c.retry(id, stopped.id)
        advanceUntilIdle()
        assertThat(assistant(id).status).isEqualTo(MessageStatus.ERROR)
        assertThat(usage.events).hasSize(1)

        // On a free model the cost is known without counts.
        models.rows.value = listOf(testModel(pricing = ModelPricing(0.0, 0.0)))
        gateway.reply = {
            emit(StreamEvent.TextDelta("Whole"))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        c.retry(id, assistant(id).id)
        advanceUntilIdle()
        assertThat(usage.events.last().costUsd).isEqualTo(0.0)
        assertThat(usage.events).hasSize(2)
    }

    @Test
    fun `an error is stored redacted, keeps partial text, and retry adds a sibling`() = runTest {
        gateway.reply = {
            emit(StreamEvent.TextDelta("Half"))
            throw LlmError.Overloaded(ErrorDetails(529, providerMessage = "busy, key sk-test-abcdef123"), null)
        }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceUntilIdle()
        val failed = assistant(id)
        assertThat(failed.status).isEqualTo(MessageStatus.ERROR)
        assertThat(failed.errorCode).isEqualTo("overloaded")
        assertThat(failed.errorMessage).isEqualTo("busy, key ***")
        assertThat(failed.text()).isEqualTo("Half")
        assertThat(gateway.completed).isEmpty()

        gateway.reply = {
            emit(StreamEvent.TextDelta("Whole"))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        assertThat(c.retry(id, failed.id)).isTrue()
        advanceUntilIdle()
        val all = conversations.messagesOf(id)
        assertThat(all.map { it.text() }).containsExactly("hi", "Half", "Whole").inOrder()
        assertThat(all[2].parentId).isEqualTo(failed.parentId)
        assertThat(conversations.getConversation(id)!!.activeLeafId).isEqualTo(all[2].id)
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("A short title")
    }

    @Test
    fun `retry replaces a failure without text`() = runTest {
        gateway.reply = { throw LlmError.MissingApiKey() }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceUntilIdle()
        assertThat(assistant(id).errorCode).isEqualTo("missing_key")
        val failedId = assistant(id).id
        gateway.reply = {
            emit(StreamEvent.TextDelta("ok"))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        c.retry(id, failedId)
        advanceUntilIdle()
        assertThat(conversations.messagesOf(id)).hasSize(2)
        assertThat(conversations.messages.value).doesNotContainKey(failedId)
        assertThat(c.retry(id, "nope")).isFalse()
    }

    @Test
    fun `unanswered questions are merged into one user turn`() = runTest {
        gateway.reply = { throw LlmError.Timeout(lanHost = false) }
        val c = coordinator()
        val id = c.startConversation("first")
        advanceUntilIdle()
        c.send(id, "second")
        advanceUntilIdle()
        val message = gateway.streamed.last().second.messages.single()
        val text = (message.parts.single() as LlmPart.Text).text
        assertThat(text).contains("first")
        assertThat(text).contains("second")
    }

    @Test
    fun `without a model the reply fails with no_model`() = runTest {
        settings.update { it.copy(activeModelRef = null) }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceUntilIdle()
        assertThat(assistant(id).errorCode).isEqualTo("no_model")
        assertThat(gateway.streamed).isEmpty()
    }

    @Test
    fun `conversations stream independently`() = runTest {
        gateway.reply = { awaitCancellation() }
        val c = coordinator()
        val a = c.startConversation("a")
        val b = c.startConversation("b")
        runCurrent()
        assertThat(gateway.streamed).hasSize(2)
        c.stop(a)
        runCurrent()
        assertThat(c.live.value.getValue(a).status).isEqualTo(MessageStatus.CANCELLED)
        assertThat(c.live.value.getValue(b).status).isEqualTo(MessageStatus.STREAMING)
        c.stop(b)
    }

    @Test
    fun `deleting the provider mid-stream keeps the text, deleting the thread is harmless`() = runTest {
        conversations.rejectSave = { it.providerId != null }
        val c = coordinator()
        val id = c.startConversation("hi")
        advanceUntilIdle()
        assertThat(assistant(id).status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(assistant(id).providerId).isNull()

        gateway.reply = {
            delay(1_000)
            emit(StreamEvent.TextDelta("late"))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        val gone = c.startConversation("bye")
        advanceTimeBy(100)
        conversations.deleteConversation(gone)
        conversations.rejectSave = { it.conversationId == gone }
        advanceUntilIdle()
        assertThat(conversations.messagesOf(gone)).isEmpty()
    }

    @Test
    fun `long threads report where the sent window starts`() = runTest {
        models.saveModels(listOf(testModel(contextWindow = 1_000, maxOutputTokens = 100)))
        gateway.reply = {
            emit(StreamEvent.TextDelta("y".repeat(700)))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        val c = coordinator()
        val id = c.startConversation("x".repeat(700))
        advanceUntilIdle()
        assertThat(c.windowStart.value).isEmpty()
        c.send(id, "x".repeat(700))
        advanceUntilIdle()
        c.send(id, "latest")
        advanceUntilIdle()
        val start = c.windowStart.value.getValue(id)
        assertThat(conversations.messages.value.getValue(start).role).isEqualTo(MessageRole.USER)
        assertThat(gateway.streamed.last().second.messages.size).isLessThan(5)
    }

    @Test
    fun `titles use the preset's utility model, respect user titles and survive failures`() = runTest {
        val preset =
            ProviderPreset(
                "anthropic",
                "Anthropic",
                "cloud",
                ApiFormat.ANTHROPIC_MESSAGES,
                "https://api.anthropic.com",
                PresetAuth(
                    AuthScheme.X_API_KEY
                ),
                utilityModelId = "claude-haiku-5-5"
            )
        catalog = MemCatalog(PresetCatalog(1, "t", listOf(preset)))
        providers.saveProvider(testProvider(presetId = "anthropic"))
        models.saveModels(listOf(testModel(id = "haiku", modelId = "claude-haiku-5-5")))
        val c = coordinator()
        val id = c.startConversation("hi")
        conversations.updateConversation(id) { it.copy(title = "Mine", titleSource = TitleSource.USER) }
        advanceUntilIdle()
        assertThat(conversations.getConversation(id)!!.title).isEqualTo("Mine")
        assertThat(gateway.completed).isEmpty()

        gateway.completion = null
        val other = c.startConversation("keep me")
        advanceUntilIdle()
        assertThat(gateway.completed.single().first.model.id).isEqualTo("haiku")
        assertThat(conversations.getConversation(other)!!.title).isEqualTo("keep me")
    }

    private fun path(id: String): List<Message> = runBlocking {
        ThreadPath.compute(conversations.messagesOf(id), conversations.getConversation(id)!!.activeLeafId)
    }

    @Test
    fun `regenerate adds a variant anywhere and switching shows its continuation`() = runTest {
        val c = coordinator()
        val id = c.startConversation("One")
        advanceUntilIdle()
        c.send(id, "Two")
        advanceUntilIdle()
        val original = path(id)
        assertThat(original.map { it.text() }).containsExactly("One", "Hello there.", "Two", "Hello there.").inOrder()

        assertThat(c.retry(id, original[1].id)).isTrue()
        advanceUntilIdle()
        val branched = path(id)
        assertThat(branched).hasSize(2)
        assertThat(branched[1].parentId).isEqualTo(original[0].id)
        assertThat(branched[1].id).isNotEqualTo(original[1].id)
        // The new branch starts from the question, so later messages are not sent.
        assertThat(gateway.streamed.last().second.messages).hasSize(1)

        assertThat(c.showVariant(id, original[1].id)).isTrue()
        assertThat(path(id).map { it.id }).isEqualTo(original.map { it.id })
        assertThat(c.showVariant(id, "nope")).isFalse()
    }

    @Test
    fun `editing a question keeps its images and the old version`() = runTest {
        val c = coordinator()
        val id = c.startConversation("What is this?", listOf(Attachment("a.jpg", "image/jpeg", 4, 3)))
        advanceUntilIdle()
        val question = path(id).first()
        assertThat(c.edit(id, question.id, "And where?")).isTrue()
        advanceUntilIdle()
        val edited = path(id).first()
        assertThat(edited.text()).isEqualTo("And where?")
        assertThat(edited.images().map { it.path }).containsExactly("a.jpg")
        assertThat(ThreadPath.siblings(conversations.messagesOf(id), edited.id)).hasSize(2)
        assertThat(c.edit(id, "nope", "x")).isFalse()

        // Both versions use the image, so it goes only with the last of them.
        assertThat(c.deleteMessage(id, edited.id)).isTrue()
        assertThat(store.deleted).isEmpty()
        assertThat(path(id).first().id).isEqualTo(question.id)
        assertThat(path(id)).hasSize(2) // the other version, with its reply
        c.deleteMessage(id, question.id)
        assertThat(store.deleted).containsExactly("a.jpg")
        assertThat(path(id)).isEmpty()
        assertThat(c.send(id, "Fresh start")).isTrue()
        advanceUntilIdle()
        assertThat(path(id)).hasSize(2)
    }

    @Test
    fun `branches cannot change while a reply is streaming`() = runTest {
        gateway.reply = {
            emit(StreamEvent.TextDelta("a"))
            delay(1_000)
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        val c = coordinator()
        val id = c.startConversation("One")
        advanceTimeBy(100)
        val question = conversations.messagesOf(id).first()
        assertThat(c.deleteMessage(id, question.id)).isFalse()
        assertThat(c.edit(id, question.id, "x")).isFalse()
        assertThat(c.showVariant(id, question.id)).isFalse()
        advanceUntilIdle()
        assertThat(path(id).map { it.text() }).containsExactly("One", "a").inOrder()
    }

    @Test
    fun `images go to models that can see them, others are told`() = runTest {
        val images = listOf(Attachment("a.jpg", "image/jpeg", 4, 3), Attachment("gone.jpg", "image/jpeg", 4, 3))
        store.missing += "gone.jpg"
        models.saveModels(listOf(testModel(capabilities = ModelCapabilities(vision = true))))
        val c = coordinator()
        val id = c.startConversation("", images)
        assertThat(conversations.getConversation(id)!!.title).isNull()
        advanceUntilIdle()
        val parts = gateway.streamed.last().second.messages.single().parts
        assertThat(parts.first()).isEqualTo(LlmPart.Image("image/jpeg", "b64:a.jpg"))
        assertThat((parts.last() as LlmPart.Text).text).startsWith("[1 image not included]\n<sent_at>")
        assertThat(parts).hasSize(2)

        models.saveModels(listOf(testModel(capabilities = ModelCapabilities(vision = false))))
        c.send(id, "And now?")
        advanceUntilIdle()
        val later = gateway.streamed.last().second.messages
        assertThat(later.flatMap { it.parts }.filterIsInstance<LlmPart.Image>()).isEmpty()
        assertThat((later.first().parts.single() as LlmPart.Text).text).startsWith("[2 images not included]")
    }
}
