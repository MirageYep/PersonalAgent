package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemUsage
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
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

    private fun TestScope.coordinator(): GenerationCoordinator {
        val clock = Clock { currentTime }
        var next = 0
        val ids = IdGenerator { "id${next++}" }
        val personas = MemPersonas(BuiltinPersonas.all(0))
        return GenerationCoordinator(
            conversations,
            settings,
            MemProfile(),
            usage,
            TargetResolver(providers, models, personas, settings),
            gateway,
            TitleGenerator(gateway, conversations, providers, models, settings, catalog),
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
}
