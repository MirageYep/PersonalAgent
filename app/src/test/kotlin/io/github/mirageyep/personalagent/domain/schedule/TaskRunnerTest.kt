package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** One attempt of a scheduled task (PLAN §9.5.2). */
class TaskRunnerTest {
    private lateinit var w: ChatWorld

    private class Log : TaskRunner.Events {
        val lines = mutableListOf<String>()
        var end: RunEnd? = null

        override fun up() {
            lines += "up"
        }

        var opened: String? = null
        var prompt: String? = null

        override fun opens(chatId: String) {
            opened = chatId
        }

        override suspend fun sent(chatId: String, promptId: String) {
            lines += "chat"
            prompt = promptId
        }

        override suspend fun ended(end: RunEnd) {
            lines += "ended"
            this.end = end
        }
    }

    private fun runnerTest(block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this) { currentTime }
        w.models.rows.value = listOf(testModel(pricing = null))
        block()
    }

    private fun runner(startup: StartupGate = w.startup) =
        TaskRunner(w.work, startup, w.coordinator, w.conversations, w.week, w.journal)

    private suspend fun attempt(chatId: String? = null) =
        Log().also { runner().run(testTask(), chatId, byHand = false, it) }.end!!

    private fun answer(text: String) {
        w.gateway.reply = {
            emit(StreamEvent.TextDelta(text))
            emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 1_000, outputTokens = 100)))
        }
    }

    private fun fail(error: LlmError) {
        w.gateway.reply = { throw error }
    }

    @Test
    fun `the prompt goes out in a chat named after the task, with its own persona, model and level`() = runnerTest {
        val low = ModelCapabilities(reasoning = true, reasoningEfforts = listOf(ReasoningEffort.LOW))
        val fast = testModel(id = "m2", modelId = "fast", capabilities = low, pricing = null)
        w.models.rows.value = listOf(testModel(), fast)
        val log = Log()
        val task =
            testTask().copy(personaId = BuiltinPersonas.COACH_ID, modelRef = "m2", effort = ReasoningEffort.LOW)
        runner().run(task, null, byHand = false, log)

        assertThat(log.lines).containsExactly("up", "chat", "ended").inOrder()
        val chat = w.conversations.conversations.value.values.single()
        assertThat(log.end).isEqualTo(RunEnd(TaskResult.DONE, chat.id, "Hello there."))
        assertThat(listOf(chat.title, chat.taskId, chat.personaId, chat.modelOverrideRef, chat.effortOverride))
            .containsExactly("Morning news", "task", BuiltinPersonas.COACH_ID, "m2", ReasoningEffort.LOW).inOrder()
        val request = w.gateway.streamed.single().second
        assertThat(request.modelId to request.reasoningEffort).isEqualTo("fast" to ReasoningEffort.LOW)
        assertThat((request.messages.single().parts.single() as LlmPart.Text).text)
            .endsWith("</scheduled_task>\nFind three good pieces of news.")
        assertThat(w.work.kept).isEmpty()
    }

    @Test
    fun `the week goes along as a file, and the reply stays off the web`() = runnerTest {
        w.models.rows.value = listOf(testModel(capabilities = ModelCapabilities(tools = true), pricing = null))
        w.coordinator.awaitReply(w.coordinator.startConversation("I ran 10 km today."))
        val task = testTask().copy(prompt = "Look back, also at https://example.org.", withWeek = true)
        for (withWeek in listOf(true, false)) {
            runner().run(task.copy(withWeek = withWeek), null, byHand = false, Log())
            val request = w.gateway.streamed.last().second
            val text = (request.messages.single().parts.single() as LlmPart.Text).text
            assertThat("<file name=\"week.md\">" in text).isEqualTo(withWeek)
            assertThat("I ran 10 km today." in text).isEqualTo(withWeek)
            assertThat(request.webSearch != null).isEqualTo(!withWeek)
            assertThat(request.tools.any { it.name == EverydayTools.WEB_FETCH }).isEqualTo(!withWeek)
        }
    }

    @Test
    fun `without a word from the user there is no week to send`() = runnerTest {
        val log = Log()
        runner().run(testTask().copy(withWeek = true), null, byHand = false, log)
        assertThat(log.lines).containsExactly("up", "ended").inOrder()
        assertThat(log.end).isEqualTo(RunEnd(TaskResult.SKIPPED))
        assertThat(w.conversations.conversations.value).isEmpty()
        assertThat(w.gateway.streamed).isEmpty()
    }

    @Test
    fun `nothing is sent when Android refuses`() = runnerTest {
        w.work.allowed = false
        val log = Log()
        runner().run(testTask(), null, byHand = false, log)
        assertThat(log.lines).containsExactly("ended")
        assertThat(log.end).isEqualTo(RunEnd(TaskResult.REFUSED, again = true))
        assertThat(w.conversations.conversations.value).isEmpty()
        assertThat(w.gateway.streamed).isEmpty()
    }

    @Test
    fun `it ends while the network is still kept, and starts after the replies of the old process are marked`() =
        runnerTest {
            val gate = StartupGate()
            var keptAtTheEnd: List<String>? = null
            val events =
                object : TaskRunner.Events {
                    override fun up() = Unit

                    override fun opens(chatId: String) = Unit

                    override suspend fun sent(chatId: String, promptId: String) = Unit

                    override suspend fun ended(end: RunEnd) {
                        keptAtTheEnd = w.work.kept.toList()
                    }
                }
            val job = launch { runner(gate).run(testTask(), null, byHand = false, events) }
            runCurrent()
            assertThat(w.gateway.streamed).isEmpty()
            gate.open()
            job.join()
            assertThat(keptAtTheEnd).containsExactly("task")
        }

    @Test
    fun `an error that passes is worth another attempt, any other is not`() = runnerTest {
        val details = ErrorDetails(500)
        val passing =
            listOf(
                LlmError.Network(NetKind.DNS),
                LlmError.Network(NetKind.RESET),
                LlmError.Timeout(lanHost = false),
                LlmError.RateLimited(details, null),
                LlmError.Overloaded(details, null),
                LlmError.ServerError(details)
            )
        for (error in passing) {
            fail(error)
            assertThat(attempt().run { Triple(result, again, text) })
                .isEqualTo(Triple(TaskResult.FAILED, true, null))
        }
        val lasting =
            listOf(
                LlmError.Unauthorized(details),
                LlmError.InsufficientQuota(details),
                LlmError.Network(NetKind.LAN_BLOCKED)
            )
        for (error in lasting) {
            fail(error)
            assertThat(attempt().run { result to again }).isEqualTo(TaskResult.FAILED to false)
        }
        answer("  ")
        assertThat(attempt().run { Triple(result, again, text) }).isEqualTo(Triple(TaskResult.FAILED, false, null))
    }

    @Test
    fun `another attempt answers in the same chat, and its cost counts both`() = runnerTest {
        w.models.rows.value = listOf(testModel(pricing = ModelPricing(inputPerMTok = 1.0, outputPerMTok = 10.0)))
        // The first one breaks off after its first step was paid for.
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("One mom"))
            emit(StreamEvent.UsageUpdate(TokenUsage(inputTokens = 1_000, outputTokens = 100)))
            throw LlmError.Network(NetKind.RESET)
        }
        val first = attempt()
        assertThat(first.result to first.costUsd).isEqualTo(TaskResult.FAILED to 0.002)
        answer("The news.")
        val second = attempt(first.chatId)
        assertThat(second).isEqualTo(RunEnd(TaskResult.DONE, first.chatId, "The news.", costUsd = 0.004))
        assertThat(w.conversations.conversations.value).hasSize(1)
        val prompts = w.gateway.streamed.map { (_, r) -> (r.messages.single().parts.single() as LlmPart.Text).text }
        assertThat(prompts.toSet()).hasSize(1)
    }

    @Test
    fun `it does not go on where the user did, or where the chat is gone`() = runnerTest {
        fail(LlmError.Network(NetKind.DNS))
        val chat = attempt().chatId!!
        answer("Hi!")
        w.coordinator.send(chat, "Never mind, what is new?")
        w.coordinator.awaitReply(chat)
        assertThat(attempt(chat)).isEqualTo(RunEnd(TaskResult.STOPPED, chat))
        w.conversations.deleteConversation(chat)
        assertThat(attempt(chat).result).isEqualTo(TaskResult.STOPPED)
        assertThat(w.gateway.streamed).hasSize(2)
    }

    @Test
    fun `an answer that came just before the process died is the answer of the run`() = runnerTest {
        answer("The news.")
        val chat = attempt().chatId!!
        assertThat(attempt(chat)).isEqualTo(RunEnd(TaskResult.DONE, chat, "The news."))
        assertThat(w.gateway.streamed).hasSize(1)
    }

    @Test
    fun `a reply that takes more than 20 minutes is stopped, and what came stays`() = runnerTest {
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("Once upon a time"))
            awaitCancellation()
        }
        val end = attempt()
        assertThat(currentTime).isEqualTo(TaskRunner.LIMIT_MS)
        assertThat(end.run { Triple(result, again, text) }).isEqualTo(Triple(TaskResult.FAILED, false, null))
        val reply = w.conversations.messagesOf(end.chatId!!).last()
        assertThat(reply.status to reply.text()).isEqualTo(MessageStatus.CANCELLED to "Once upon a time")
    }

    @Test
    fun `a reply the user stops or whose chat they delete ends the run`() = runnerTest {
        for (delete in listOf(false, true)) {
            w.gateway.reply = { awaitCancellation() }
            val log = Log()
            val job = launch { runner().run(testTask(), null, byHand = false, log) }
            runCurrent()
            val chat = w.conversations.conversations.value.values.last()
            w.coordinator.stop(chat.id)
            if (delete) w.conversations.deleteConversation(chat.id)
            job.join()
            assertThat(log.end).isEqualTo(RunEnd(TaskResult.STOPPED, chat.id.takeUnless { delete }))
        }
    }

    @Test
    fun `a run that is cancelled stops its reply and tells nothing more`() = runnerTest {
        w.gateway.reply = { awaitCancellation() }
        val log = Log()
        val job = launch { runner().run(testTask(), null, byHand = false, log) }
        runCurrent()
        job.cancel()
        job.join()
        assertThat(log.lines).containsExactly("up", "chat").inOrder()
        val chat = w.conversations.conversations.value.values.single()
        assertThat(w.conversations.messagesOf(chat.id).last().status).isEqualTo(MessageStatus.CANCELLED)
        assertThat(w.work.kept).isEmpty()
    }

    @Test
    fun `runs that start by themselves take turns, one started by hand does not wait`() = runnerTest {
        w.gateway.reply = { awaitCancellation() }
        val runner = runner()
        val jobs =
            listOf("a" to false, "b" to false, "c" to true).map { (id, byHand) ->
                launch { runner.run(testTask(id), null, byHand, Log()) }.also { runCurrent() }
            }
        fun chats() = w.conversations.conversations.value.values.map { it.taskId }
        assertThat(chats()).containsExactly("a", "c")
        // All of them keep the network, also the one that waits.
        assertThat(w.work.kept).containsExactly("a", "b", "c")
        jobs[0].cancel()
        runCurrent()
        assertThat(chats()).containsExactly("a", "c", "b")
        jobs.forEach { it.cancel() }
    }

    @Test
    fun `the text for the notification is the answer, not what was said before the tools, and none in incognito`() =
        runnerTest {
            w.models.rows.value = listOf(testModel(capabilities = ModelCapabilities(tools = true), pricing = null))
            var step = 0
            w.gateway.reply = {
                if (step++ % 2 == 0) {
                    emit(StreamEvent.TextDelta("Let me look at the clock."))
                    emit(StreamEvent.ToolCallStart(0, "call", EverydayTools.GET_TIME))
                    emit(StreamEvent.ToolCallComplete(0, "call", EverydayTools.GET_TIME, "{}", null))
                    emit(StreamEvent.Completed(StopReason.TOOL_USE, null))
                } else {
                    emit(StreamEvent.TextDelta("Good morning!"))
                    emit(StreamEvent.Completed(StopReason.END_TURN, null))
                }
            }
            assertThat(attempt().text).isEqualTo("Good morning!")
            w.settings.update { it.copy(incognitoDefault = true) }
            assertThat(attempt().run { result to text }).isEqualTo(TaskResult.DONE to null)
        }

    private suspend fun journal(): String {
        w.journal.setOn(true, "Journal")
        return checkNotNull(w.journal.open("Journal"))
    }

    private suspend fun write(chat: String, text: String) {
        assertThat(w.coordinator.send(chat, text)).isTrue()
        w.coordinator.awaitReply(chat)
    }

    private val inJournal = testTask().copy(inJournal = true, personaId = BuiltinPersonas.COACH_ID)

    private fun visible(chat: String) = ThreadPath.compute(
        w.conversations.messagesOf(chat),
        w.conversations.conversations.value.getValue(chat).activeLeafId
    ).map { it.text() }

    @Test
    fun `in the journal a run sends only its own prompt, and hides nothing`() = runnerTest {
        val chat = journal()
        write(chat, "Mia called today.")
        answer("The news.")
        val log = Log()
        runner().run(inJournal, null, byHand = false, log)
        assertThat(log.opened).isEqualTo(chat)
        assertThat(log.end).isEqualTo(RunEnd(TaskResult.DONE, chat, "The news.", messageId = log.prompt))
        val request = w.gateway.streamed.last().second
        assertThat(request.messages).hasSize(1)
        assertThat(request.toString()).doesNotContain("Mia")
        assertThat(visible(chat))
            .containsExactly("Mia called today.", "Hello there.", testTask().prompt, "The news.").inOrder()
        assertThat(w.conversations.conversations.value.keys).containsExactly(chat)
        assertThat(w.conversations.getConversation(chat)!!.personaId).isEqualTo(BuiltinPersonas.JOURNAL_ID)
        assertThat(w.conversations.getConversation(chat)!!.taskId).isNull()
    }

    @Test
    fun `with the journal off or gone a run makes a chat of its own`() = runnerTest {
        val chat = journal()
        write(chat, "Hi")
        w.journal.setOn(false, "Journal")
        val off = Log().also { runner().run(inJournal, null, byHand = false, it) }.end!!
        assertThat(off.chatId).isNotEqualTo(chat)
        assertThat(off.messageId).isNull()
        w.journal.setOn(true, "Journal")
        w.conversations.deleteConversation(chat)
        val gone = Log().also { runner().run(inJournal, null, byHand = false, it) }.end!!
        assertThat(w.conversations.getConversation(gone.chatId!!)!!.taskId).isEqualTo("task")
    }

    @Test
    fun `a run waits for the reply that is being written, and gives up for now after two minutes`() = runnerTest {
        val chat = journal()
        val go = CompletableDeferred<Unit>()
        w.gateway.reply = {
            go.await()
            emit(StreamEvent.TextDelta("Good night."))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        assertThat(w.coordinator.send(chat, "Good night")).isTrue()
        val late = Log().also { runner().run(inJournal, null, byHand = false, it) }
        assertThat(currentTime).isEqualTo(TaskRunner.BUSY_MS)
        assertThat(late.opened).isEqualTo(chat)
        assertThat(late.lines).containsExactly("up", "ended").inOrder()
        assertThat(late.end).isEqualTo(RunEnd(TaskResult.FAILED, chat, again = true))

        val log = Log()
        val job = launch { runner().run(inJournal, null, byHand = false, log) }
        runCurrent()
        assertThat(w.gateway.streamed).hasSize(1)
        go.complete(Unit)
        job.join()
        assertThat(log.end?.result).isEqualTo(TaskResult.DONE)
        assertThat(visible(chat)).hasSize(4)
    }

    @Test
    fun `another attempt in the journal retries at the end, and starts anew when something came after`() = runnerTest {
        w.models.rows.value = listOf(testModel(pricing = ModelPricing(inputPerMTok = 1.0, outputPerMTok = 10.0)))
        val chat = journal()
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("One mom"))
            emit(StreamEvent.UsageUpdate(TokenUsage(inputTokens = 1_000, outputTokens = 100)))
            throw LlmError.Network(NetKind.RESET)
        }
        val first = Log().also { runner().run(inJournal, null, byHand = false, it) }
        assertThat(first.end!!.run { Triple(result, again, costUsd) })
            .isEqualTo(Triple(TaskResult.FAILED, true, 0.002))
        val second = Log().also { runner().run(inJournal, chat, byHand = false, it, first.prompt) }
        assertThat(second.end!!.costUsd).isEqualTo(0.004)
        assertThat(w.conversations.messagesOf(chat).count { it.taskId != null }).isEqualTo(1)

        answer("Sleep well.")
        write(chat, "Good night")
        answer("The news.")
        val third = Log().also { runner().run(inJournal, chat, byHand = false, it, first.prompt) }
        assertThat(third.prompt).isNotEqualTo(first.prompt)
        assertThat(third.end).isEqualTo(RunEnd(TaskResult.DONE, chat, "The news.", 0.002, messageId = third.prompt))
        val prompt = testTask().prompt
        assertThat(visible(chat))
            .containsExactly(prompt, "One mom", "Good night", "Sleep well.", prompt, "The news.").inOrder()

        // An answer that came counts, whatever the user wrote after it, and a stopped or deleted one ends the run.
        write(chat, "Thanks")
        val sent = w.gateway.streamed.size
        assertThat(Log().also { runner().run(inJournal, chat, byHand = false, it, third.prompt) }.end)
            .isEqualTo(third.end)
        w.conversations.deleteMessage(third.prompt!!)
        assertThat(Log().also { runner().run(inJournal, chat, byHand = false, it, third.prompt) }.end)
            .isEqualTo(RunEnd(TaskResult.STOPPED, chat))
        assertThat(w.gateway.streamed).hasSize(sent)
    }

    @Test
    fun `a run in the journal that is cancelled stops only its own reply`() = runnerTest {
        val chat = journal()
        w.gateway.reply = { awaitCancellation() }
        val log = Log()
        val job = launch { runner().run(inJournal, null, byHand = false, log) }
        runCurrent()
        w.coordinator.stop(chat, to = "something else")
        runCurrent()
        assertThat(job.isActive).isTrue()
        job.cancel()
        job.join()
        assertThat(w.conversations.messagesOf(chat).last().status).isEqualTo(MessageStatus.CANCELLED)
    }
}
