package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.ToolTranscript
import io.github.mirageyep.personalagent.domain.tools.shell.ShellFailure
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRequest
import io.github.mirageyep.personalagent.domain.tools.shell.ShellResult
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.domain.tools.shell.ShellUnavailable
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The agent loop (PLAN §9.2.5) on in-memory storage with a scripted model and a fake Termux. */
@OptIn(ExperimentalCoroutinesApi::class)
class GenerationCoordinatorToolsTest {
    private lateinit var w: ChatWorld
    private val call = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-sonnet-5-5", "{}")

    /** Each request is answered by the step it is: the number of tool turns after the last user turn. */
    private fun script(vararg steps: suspend FlowCollector<StreamEvent>.() -> Unit) {
        w.gateway.reply = { request ->
            val step = request.messages.takeLastWhile { it.role != LlmRole.USER }.count { it.role == LlmRole.TOOL }
            steps[minOf(step, steps.lastIndex)].invoke(this)
        }
    }

    private fun toolCall(id: String, name: String, args: String): suspend FlowCollector<StreamEvent>.() -> Unit = {
        emit(StreamEvent.ToolCallStart(0, id, name))
        emit(StreamEvent.ToolCallDelta(0, args))
        emit(StreamEvent.ToolCallComplete(0, id, name, args, call))
        emit(StreamEvent.Completed(StopReason.TOOL_USE, TokenUsage(inputTokens = 100, outputTokens = 10)))
    }

    private fun answer(text: String): suspend FlowCollector<StreamEvent>.() -> Unit = {
        emit(StreamEvent.TextDelta(text))
        emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 200, outputTokens = 20)))
    }

    private fun envelope(header: String, vararg payloads: String) =
        ShellResult(0, "CUPCAKE1 $header\n" + payloads.joinToString("") { Base64.encode(it.toByteArray()) + "\n" }, "")

    /** Coding tools alone: everyday tools have their own tests. */
    private fun toolsTest(
        settings: AppSettings = AppSettings(activeModelRef = "m1"),
        block: suspend TestScope.() -> Unit
    ) = runTest {
        w = ChatWorld(this, settings.copy(everydayTools = false, webSearch = false)) { currentTime }
        w.models.rows.value = listOf(testModel(capabilities = ModelCapabilities(tools = true)))
        w.shell.respond = { r ->
            when (r.args.first()) {
                "list" -> envelope("status=ok count=1", "main.py\tf\t12")

                "run" -> envelope("status=ok exit=0 timed_out=0 ms=40 out_bytes=6 err_bytes=0", "hello\n", "")

                "chunk" -> envelope("status=error code=not_found", "x")

                "write" -> envelope(
                    "status=ok size=3 sha256=" +
                        io.github.mirageyep.personalagent.domain.tools.coding.CodingToolExecutor.sha256(
                            "hi\n".toByteArray()
                        )
                )

                else -> envelope("status=ok")
            }
        }
        w.conversations.saveConversation(testConversation("c1", 0).copy(toolsEnabled = true, workspaceDir = "demo"))
        block()
    }

    private suspend fun reply(): Message =
        w.conversations.observeMessages("c1").first().filter { it.role == MessageRole.ASSISTANT }.maxBy { it.seq }

    private fun Message.parts(type: PartType) = parts.filter { it.type == type }

    @Test
    fun `a reading tool runs without asking and its result goes back to the model`() = toolsTest {
        script(toolCall("t1", CodingTools.LIST_DIR, "{}"), answer("One file."))
        w.coordinator.send("c1", "What is in my project?")
        advanceUntilIdle()
        val m = reply()
        assertThat(m.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(
            m.parts.map {
                it.type
            }
        ).containsExactly(PartType.TOOL_CALL, PartType.TOOL_RESULT, PartType.TEXT).inOrder()
        assertThat(m.parts(PartType.TOOL_RESULT).single().toolStatus).isEqualTo(ToolRunStatus.OK)
        assertThat(m.parts(PartType.TOOL_RESULT).single().text).isEqualTo("./ (1 entry)\nmain.py  12 B")
        // Usage: one event per step, summed on the reply.
        assertThat(w.usage.events).hasSize(2)
        assertThat(m.usage).isEqualTo(TokenUsage(inputTokens = 300, outputTokens = 30))
        assertThat(m.costUsd).isWithin(1e-9).of((300 * 2.0 + 30 * 10.0) / 1_000_000)
        assertThat(w.conversations.getConversation("c1")!!.totalInTokens).isEqualTo(300)
        // The second request had the tools, the workspace block, the call and its result.
        val second = w.gateway.streamed.last().second
        assertThat(second.tools.map { it.name }).containsExactlyElementsIn(CodingTools.names).inOrder()
        assertThat(second.system).contains("Project folder: ~/cupcake/demo.")
        assertThat(second.replayThinking).isTrue()
        val tool = second.messages.last()
        assertThat(tool.role).isEqualTo(LlmRole.TOOL)
        assertThat((tool.parts.single() as LlmPart.ToolResult).callId).isEqualTo("t1")
        // The workspace argument went to the script.
        assertThat(w.shell.requests.single().args.take(3)).containsExactly("list", "~/cupcake", "demo").inOrder()
    }

    @Test
    fun `a chat is at work while it streams or runs a tool, not while it waits for the user`() = toolsTest {
        val seen = mutableListOf<Set<String>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { w.coordinator.working.collect { seen += it } }
        script(toolCall("t1", CodingTools.RUN_SHELL, """{"command":"echo hi"}"""), answer("Done."))
        w.coordinator.send("c1", "Run it")
        runCurrent()
        assertThat(w.coordinator.toolActivity.value["c1"]?.state).isEqualTo(ToolActivity.State.WAITING)
        assertThat(seen).containsExactly(emptySet<String>(), setOf("c1"), emptySet<String>()).inOrder()
        w.coordinator.decide("c1", "t1", ApprovalDecision.ALLOW_ONCE)
        advanceUntilIdle()
        assertThat(seen.drop(3)).containsExactly(setOf("c1"), emptySet<String>()).inOrder()
    }

    @Test
    fun `after a command read a web page, changes ask even when they are allowed`() = toolsTest(
        AppSettings(
            activeModelRef = "m1",
            toolPolicies =
                mapOf(CodingTools.RUN_SHELL to ToolPolicy.AUTO, CodingTools.WRITE_FILE to ToolPolicy.AUTO)
        )
    ) {
        val write = """{"path":"a.txt","content":"hi\\n"}"""
        script(
            toolCall("t1", CodingTools.RUN_SHELL, """{"command":"curl -s http://localhost:3000"}"""),
            toolCall("t2", CodingTools.WRITE_FILE, write),
            toolCall("t3", CodingTools.RUN_SHELL, """{"command":"curl -s https://example.com"}"""),
            toolCall("t4", CodingTools.WRITE_FILE, write),
            answer("Done.")
        )
        w.coordinator.send("c1", "Go")
        runCurrent()
        val waiting = w.coordinator.toolActivity.value.getValue("c1")
        assertThat(waiting.callId to waiting.askReason).isEqualTo("t4" to AskReason.WEB_CONTENT)
        w.coordinator.decide("c1", "t4", ApprovalDecision.DENY)
        advanceUntilIdle()
    }

    @Test
    fun `the system prompt and tools are the same in every step and the next turn`() = toolsTest {
        script(toolCall("t1", CodingTools.LIST_DIR, "{}"), answer("Done."))
        w.coordinator.send("c1", "First")
        advanceUntilIdle()
        w.coordinator.send("c1", "Second")
        advanceUntilIdle()
        val requests = w.gateway.streamed.map { it.second }
        assertThat(requests).hasSize(4)
        assertThat(requests.map { it.system }.toSet()).hasSize(1)
        assertThat(requests.map { it.tools }.toSet()).hasSize(1)
        // Each request starts with the previous one's messages.
        for (i in 1 until requests.size) {
            val before = requests[i - 1].messages
            assertThat(requests[i].messages.take(before.size)).isEqualTo(before)
        }
    }

    @Test
    fun `persona, model and level chosen during a reply count from the next one`() = toolsTest {
        val levels =
            ModelCapabilities(
                tools = true,
                reasoning = true,
                reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH)
            )
        w.models.rows.value = listOf(testModel(capabilities = levels), testModel("m2", capabilities = levels))
        val coach = BuiltinPersonas.all(0).first { it.id == BuiltinPersonas.COACH_ID }
        script(
            {
                w.threads.setTarget("c1", coach.id, "m2", ReasoningEffort.HIGH)
                toolCall("t1", CodingTools.LIST_DIR, "{}").invoke(this)
            },
            answer("Done.")
        )
        w.coordinator.send("c1", "First")
        advanceUntilIdle()
        w.coordinator.send("c1", "Second")
        advanceUntilIdle()
        val (targets, requests) = w.gateway.streamed.unzip()
        assertThat(targets.map { it.model.id }).containsExactly("m1", "m1", "m2", "m2").inOrder()
        assertThat(requests.map { it.reasoningEffort })
            .containsExactly(null, null, ReasoningEffort.HIGH, ReasoningEffort.HIGH).inOrder()
        assertThat(requests[1].system).isEqualTo(requests[0].system)
        assertThat(requests[0].system).doesNotContain(coach.systemPrompt)
        assertThat(requests[2].system).contains(coach.systemPrompt)
        assertThat(requests[3].system).isEqualTo(requests[2].system)
    }

    @Test
    fun `with tools offered, earlier plain replies keep their thinking for the provider`() = toolsTest {
        script(
            {
                emit(StreamEvent.ThinkingDelta("Plan"))
                emit(StreamEvent.ThinkingComplete("sig", ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "m", "{}")))
                emit(StreamEvent.TextDelta("Hello."))
                emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 10, outputTokens = 2)))
            },
            answer("Again.")
        )
        w.coordinator.send("c1", "First")
        advanceUntilIdle()
        w.coordinator.send("c1", "Second")
        advanceUntilIdle()
        val second = w.gateway.streamed.last().second
        assertThat(second.replayThinking).isTrue()
        val earlier = second.messages.first { it.role == LlmRole.ASSISTANT }
        assertThat(earlier.parts.filterIsInstance<LlmPart.Thinking>().single().text).isEqualTo("Plan")
        assertThat(earlier.parts.filterIsInstance<LlmPart.Text>().single().text).isEqualTo("Hello.")
    }

    @Test
    fun `asking tools wait for approval, then allow once and allow for the thread`() = toolsTest {
        script(
            toolCall("t1", CodingTools.RUN_SHELL, """{"command":"echo hello"}"""),
            toolCall("t2", CodingTools.RUN_SHELL, """{"command":"echo again"}"""),
            toolCall("t3", CodingTools.RUN_SHELL, """{"command":"echo third"}"""),
            answer("Ran it.")
        )
        w.coordinator.send("c1", "Run it")
        runCurrent()
        val waiting = w.coordinator.toolActivity.value.getValue("c1")
        assertThat(waiting.state).isEqualTo(ToolActivity.State.WAITING)
        assertThat((waiting.preview as ToolPreview.Command).command).isEqualTo("echo hello")
        assertThat(w.shell.requests).isEmpty()
        assertThat(reply().status).isEqualTo(MessageStatus.STREAMING)
        assertThat(w.coordinator.decide("c1", "t1", ApprovalDecision.ALLOW_ONCE)).isTrue()
        runCurrent()
        assertThat(w.coordinator.toolActivity.value.getValue("c1").callId).isEqualTo("t2")
        w.coordinator.decide("c1", "t2", ApprovalDecision.ALLOW_IN_THREAD)
        advanceUntilIdle()
        // The third ran without asking.
        assertThat(
            w.shell.requests.map {
                it.args.last()
            }
        ).containsExactly("echo hello", "echo again", "echo third").inOrder()
        assertThat(w.conversations.getConversation("c1")!!.toolGrants).containsExactly(CodingTools.RUN_SHELL)
        assertThat(reply().status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(w.coordinator.toolActivity.value).isEmpty()
    }

    @Test
    fun `text from the web makes allowed commands ask, and allowing for the thread stores no grant`() = toolsTest(
        AppSettings(activeModelRef = "m1", toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.AUTO))
    ) {
        // An earlier reply searched the web.
        w.conversations.saveMessage(
            Message(
                "u0",
                "c1",
                null,
                0,
                MessageRole.USER,
                MessageStatus.COMPLETE,
                createdAt = 1,
                parts = listOf(
                    MessagePart("u0-0", "u0", 0, PartType.TEXT, text = "Search it")
                )
            )
        )
        w.conversations.saveMessage(
            Message(
                "a0",
                "c1",
                "u0",
                1,
                MessageRole.ASSISTANT,
                MessageStatus.COMPLETE,
                createdAt = 2,
                parts = listOf(
                    MessagePart("a0-0", "a0", 0, PartType.SERVER_TOOL_RESULT, text = "[Web search found nothing]"),
                    MessagePart("a0-1", "a0", 1, PartType.TEXT, text = "Nothing found.")
                )
            )
        )
        w.conversations.updateConversation("c1") { it.copy(activeLeafId = "a0") }
        script(toolCall("t1", CodingTools.RUN_SHELL, """{"command":"echo hello"}"""), answer("Ran it."))
        w.coordinator.send("c1", "Run it")
        runCurrent()
        val waiting = w.coordinator.toolActivity.value.getValue("c1")
        assertThat(waiting.state).isEqualTo(ToolActivity.State.WAITING)
        assertThat(waiting.askReason).isEqualTo(AskReason.WEB_CONTENT)
        w.coordinator.decide("c1", "t1", ApprovalDecision.ALLOW_IN_THREAD)
        advanceUntilIdle()
        assertThat(w.shell.requests.map { it.args.last() }).containsExactly("echo hello")
        assertThat(w.conversations.getConversation("c1")!!.toolGrants).isEmpty()
        assertThat(reply().status).isEqualTo(MessageStatus.COMPLETE)
    }

    @Test
    fun `a declined call is reported and later calls of that step are skipped`() = toolsTest {
        w.gateway.reply = { request ->
            if (request.messages.last().role == LlmRole.TOOL) {
                answer("OK, I won't.").invoke(this)
            } else {
                emit(StreamEvent.ToolCallComplete(0, "a", CodingTools.RUN_SHELL, """{"command":"rm -rf x"}""", call))
                emit(StreamEvent.ToolCallComplete(1, "b", CodingTools.LIST_DIR, "{}", call))
                emit(StreamEvent.Completed(StopReason.TOOL_USE, null))
            }
        }
        w.coordinator.send("c1", "Clean up")
        runCurrent()
        w.coordinator.decide("c1", "a", ApprovalDecision.DENY)
        advanceUntilIdle()
        val results = reply().parts(PartType.TOOL_RESULT)
        assertThat(results.map { it.toolStatus }).containsExactly(ToolRunStatus.DENIED, ToolRunStatus.SKIPPED).inOrder()
        assertThat(results[0].text).isEqualTo(GenerationCoordinator.DENIED)
        assertThat(w.shell.requests).isEmpty()
    }

    @Test
    fun `stop while waiting leaves the call unanswered, and the next request repairs it`() = toolsTest {
        script(toolCall("t1", CodingTools.RUN_SHELL, """{"command":"make"}"""), answer("Done."))
        w.coordinator.send("c1", "Build")
        runCurrent()
        w.coordinator.stop("c1")
        advanceUntilIdle()
        val m = reply()
        assertThat(m.status).isEqualTo(MessageStatus.CANCELLED)
        assertThat(m.parts(PartType.TOOL_RESULT)).isEmpty()
        assertThat(GenerationCoordinator.canContinue(m)).isTrue()
        w.gateway.reply = { answer("Hi.").invoke(this) }
        w.coordinator.send("c1", "Never mind")
        advanceUntilIdle()
        val history = w.gateway.streamed.last().second.messages
        val repaired = history.first { it.role == LlmRole.TOOL }.parts.single() as LlmPart.ToolResult
        assertThat(repaired.content).isEqualTo(ToolTranscript.NOT_RUN)
    }

    @Test
    fun `stop while a command runs kills it in termux and keeps a result`() = toolsTest(
        AppSettings(activeModelRef = "m1", toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.AUTO))
    ) {
        script(toolCall("t1", CodingTools.RUN_SHELL, """{"command":"sleep 100"}"""), answer("Done."))
        w.shell.gate = CompletableDeferred()
        w.coordinator.send("c1", "Wait")
        runCurrent()
        assertThat(w.coordinator.toolActivity.value.getValue("c1").state).isEqualTo(ToolActivity.State.RUNNING)
        w.coordinator.stop("c1")
        advanceUntilIdle()
        val m = reply()
        assertThat(m.status).isEqualTo(MessageStatus.CANCELLED)
        assertThat(w.shell.stopped).hasSize(1)
        val result = m.parts(PartType.TOOL_RESULT).single()
        assertThat(result.toolStatus).isEqualTo(ToolRunStatus.CANCELLED)
        assertThat(result.text).startsWith("Stopped by the user")
    }

    @Test
    fun `the step limit pauses the reply and continue goes on`() = toolsTest(
        AppSettings(activeModelRef = "m1", toolMaxSteps = 6)
    ) {
        var n = 0
        w.gateway.reply = { toolCall("t${n++}", CodingTools.LIST_DIR, "{}").invoke(this) }
        w.coordinator.send("c1", "Loop")
        advanceUntilIdle()
        val paused = reply()
        assertThat(paused.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(paused.parts(PartType.TOOL_CALL)).hasSize(6)
        assertThat(paused.stopReason).isEqualTo(StopReason.TOOL_USE)
        assertThat(GenerationCoordinator.canContinue(paused)).isTrue()

        assertThat(w.coordinator.continueReply("c1", paused.id)).isTrue()
        advanceUntilIdle()
        val more = reply()
        assertThat(more.id).isEqualTo(paused.id)
        assertThat(more.parts(PartType.TOOL_CALL)).hasSize(12)
        assertThat(w.usage.events).hasSize(12)
        assertThat(more.usage!!.inputTokens).isEqualTo(1_200)
    }

    @Test
    fun `continue asks again for a call that was waiting when the reply stopped`() = toolsTest {
        script(toolCall("t1", CodingTools.RUN_SHELL, """{"command":"echo hello"}"""), answer("Ran it."))
        w.coordinator.send("c1", "Run")
        runCurrent()
        w.coordinator.stop("c1")
        advanceUntilIdle()
        val stopped = reply()
        w.coordinator.continueReply("c1", stopped.id)
        runCurrent()
        assertThat(w.coordinator.toolActivity.value.getValue("c1").callId).isEqualTo("t1")
        w.coordinator.decide("c1", "t1", ApprovalDecision.ALLOW_ONCE)
        advanceUntilIdle()
        val done = reply()
        assertThat(done.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(done.text()).isEqualTo("Ran it.")
    }

    /** The first step lists the folder. The next one emits [half] and breaks off, until the reply is continued. */
    private fun breakOff(half: suspend FlowCollector<StreamEvent>.() -> Unit) {
        var broken = false
        script(
            toolCall("t1", CodingTools.LIST_DIR, "{}"),
            {
                if (broken) {
                    answer("One file.").invoke(this)
                } else {
                    broken = true
                    half()
                    throw LlmError.Network(NetKind.INTERRUPTED)
                }
            }
        )
    }

    @Test
    fun `a reply that lost its connection goes on after its last finished tool step`() = toolsTest {
        breakOff {
            emit(StreamEvent.ThinkingDelta("One entry"))
            emit(StreamEvent.TextDelta("There is o"))
        }
        w.coordinator.send("c1", "What is in my project?")
        advanceUntilIdle()
        val failed = reply()
        assertThat(failed.status).isEqualTo(MessageStatus.ERROR)
        assertThat(failed.errorCode).isEqualTo("connection_lost")
        // What had arrived stays readable until then.
        assertThat(failed.text()).isEqualTo("There is o")
        assertThat(GenerationCoordinator.canContinue(failed)).isTrue()

        assertThat(w.coordinator.continueReply("c1", failed.id)).isTrue()
        advanceUntilIdle()
        val done = reply()
        assertThat(done.id).isEqualTo(failed.id)
        assertThat(done.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(done.errorCode).isNull()
        assertThat(done.parts.map { it.type })
            .containsExactly(PartType.TOOL_CALL, PartType.TOOL_RESULT, PartType.TEXT).inOrder()
        assertThat(done.text()).isEqualTo("One file.")
        // The folder was listed once, and the model got the same request again.
        assertThat(w.shell.requests).hasSize(1)
        val (broken, again) = w.gateway.streamed.map { it.second }.takeLast(2)
        assertThat(again).isEqualTo(broken)
    }

    @Test
    fun `on Gemini a broken reply goes on with its first thought and ends with the tool result`() = toolsTest {
        w.providers.saveProvider(testProvider().copy(apiFormat = ApiFormat.GEMINI_INTERACTIONS))
        val step = { n: Int -> ProviderReplay(ApiFormat.GEMINI_INTERACTIONS, "claude-sonnet-5-5", "{\"step\":$n}") }
        var broken = false
        script(
            {
                emit(StreamEvent.ThinkingDelta("List it"))
                emit(StreamEvent.ThinkingComplete(null, step(1)))
                emit(StreamEvent.ToolCallStart(1, "t1", CodingTools.LIST_DIR))
                emit(StreamEvent.ToolCallComplete(1, "t1", CodingTools.LIST_DIR, "{}", step(2)))
                emit(StreamEvent.Completed(StopReason.TOOL_USE, null))
            },
            {
                emit(StreamEvent.ThinkingDelta("One entry"))
                emit(StreamEvent.ThinkingComplete(null, step(3)))
                if (!broken) {
                    broken = true
                    emit(StreamEvent.TextDelta("There is o"))
                    throw LlmError.Network(NetKind.INTERRUPTED)
                }
                emit(StreamEvent.TextDelta("One file."))
                emit(StreamEvent.Completed(StopReason.END_TURN, null))
            }
        )
        w.coordinator.send("c1", "What is in my project?")
        advanceUntilIdle()
        assertThat(w.coordinator.continueReply("c1", reply().id)).isTrue()
        advanceUntilIdle()
        assertThat(reply().text()).isEqualTo("One file.")
        val (first, again) = w.gateway.streamed.map { it.second }.takeLast(2)
        assertThat(again).isEqualTo(first)
        assertThat(again.replayThinking).isTrue()
        assertThat(again.messages.map { it.role })
            .containsExactly(LlmRole.USER, LlmRole.ASSISTANT, LlmRole.TOOL).inOrder()
        assertThat(again.messages[1].parts.filterIsInstance<LlmPart.Thinking>().map { it.replay })
            .containsExactly(step(1))
    }

    @Test
    fun `a tool call that broke off is neither run nor sent back`() = toolsTest(
        AppSettings(activeModelRef = "m1", toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.AUTO))
    ) {
        breakOff {
            emit(StreamEvent.ToolCallStart(0, "t2", CodingTools.RUN_SHELL))
            emit(StreamEvent.ToolCallDelta(0, """{"command":"rm -rf build"""))
        }
        w.coordinator.send("c1", "Clean up")
        advanceUntilIdle()
        assertThat(reply().parts(PartType.TOOL_CALL)).hasSize(2)
        w.coordinator.continueReply("c1", reply().id)
        advanceUntilIdle()
        assertThat(reply().parts(PartType.TOOL_CALL).map { it.toolCallId }).containsExactly("t1")
        assertThat(reply().text()).isEqualTo("One file.")
        assertThat(w.shell.requests.map { it.args.first() }).containsExactly("list")
    }

    @Test
    fun `a reply stopped while it wrote its answer goes on after its last tool step`() = toolsTest {
        val hold = CompletableDeferred<Unit>()
        script(
            toolCall("t1", CodingTools.LIST_DIR, "{}"),
            {
                emit(StreamEvent.TextDelta("There is o"))
                hold.await()
                answer("One file.").invoke(this)
            }
        )
        w.coordinator.send("c1", "What is in my project?")
        runCurrent()
        w.coordinator.stop("c1")
        advanceUntilIdle()
        val stopped = reply()
        assertThat(stopped.text()).isEqualTo("There is o")
        assertThat(GenerationCoordinator.canContinue(stopped)).isTrue()
        // The answer now arrives in one go, so nothing of the first try may be left.
        script({ error("the tool must not run again") }, answer("One file."))
        w.coordinator.continueReply("c1", stopped.id)
        advanceUntilIdle()
        assertThat(reply().text()).isEqualTo("One file.")
    }

    @Test
    fun `only replies with a finished tool step can go on after an error`() = toolsTest {
        w.gateway.reply = {
            emit(StreamEvent.ToolCallStart(0, "t1", CodingTools.LIST_DIR))
            emit(StreamEvent.ToolCallDelta(0, "{"))
            throw LlmError.Network(NetKind.INTERRUPTED)
        }
        w.coordinator.send("c1", "Go")
        advanceUntilIdle()
        assertThat(reply().parts(PartType.TOOL_CALL)).hasSize(1)
        assertThat(GenerationCoordinator.canContinue(reply())).isFalse()
        assertThat(w.coordinator.continueReply("c1", reply().id)).isFalse()

        // A finished reply that used tools has its answer.
        script(toolCall("t1", CodingTools.LIST_DIR, "{}"), answer("One file."))
        w.coordinator.retry("c1", reply().id)
        advanceUntilIdle()
        assertThat(reply().status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(GenerationCoordinator.canContinue(reply())).isFalse()
    }

    @Test
    fun `without the tools capability or with termux missing, no tools are offered`() = toolsTest {
        w.models.rows.value = listOf(testModel())
        w.gateway.reply = { answer("Hi.").invoke(this) }
        w.coordinator.send("c1", "Hello")
        advanceUntilIdle()
        val plain = w.gateway.streamed.last().second
        assertThat(plain.tools).isEmpty()
        assertThat(plain.system).doesNotContain("<workspace>")
        assertThat(plain.replayThinking).isFalse()

        w.models.rows.value = listOf(testModel(capabilities = ModelCapabilities(tools = true)))
        w.shell.status = ShellStatus(ShellReadiness.NOT_INSTALLED)
        w.coordinator.send("c1", "Again")
        advanceUntilIdle()
        assertThat(w.gateway.streamed.last().second.tools).isEmpty()
    }

    @Test
    fun `an unreachable termux pauses the reply after that call`() = toolsTest {
        w.shell.respond = { throw ShellUnavailable(ShellFailure.EXTERNAL_APPS_OFF) }
        script(toolCall("t1", CodingTools.LIST_DIR, "{}"), answer("Should not happen."))
        w.coordinator.send("c1", "List")
        advanceUntilIdle()
        val m = reply()
        assertThat(m.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(m.parts(PartType.TOOL_RESULT).single().toolResultJson).contains("EXTERNAL_APPS_OFF")
        assertThat(w.gateway.streamed).hasSize(1)
        assertThat(GenerationCoordinator.canContinue(m)).isTrue()
    }

    @Test
    fun `bad and cut-off arguments are answered without running`() = toolsTest {
        w.gateway.reply = { request ->
            if (request.messages.last().role == LlmRole.TOOL) {
                answer("Sorry.").invoke(this)
            } else {
                emit(StreamEvent.ToolCallComplete(0, "a", "format_disk", "{}", call))
                emit(
                    StreamEvent.ToolCallComplete(1, "b", CodingTools.WRITE_FILE, """{"path":"a","content":"cut""", call)
                )
                emit(StreamEvent.Completed(StopReason.MAX_TOKENS, null))
            }
        }
        w.coordinator.send("c1", "Go")
        advanceUntilIdle()
        val results = reply().parts(PartType.TOOL_RESULT)
        assertThat(results[0].text).contains("no tool named")
        assertThat(results[1].text).isEqualTo(GenerationCoordinator.CUT_OFF)
        assertThat(results[1].toolStatus).isEqualTo(ToolRunStatus.NOT_RUN)
    }

    @Test
    fun `retry keeps a failed reply that did tool work`() = toolsTest {
        var fail = true
        w.gateway.reply = { request ->
            if (request.messages.last().role == LlmRole.TOOL && fail) {
                fail = false
                throw io.github.mirageyep.personalagent.domain.llm.LlmError.ServerError(
                    io.github.mirageyep.personalagent.domain.llm.ErrorDetails(500)
                )
            }
            if (request.messages.last().role ==
                LlmRole.TOOL
            ) {
                answer("Done.").invoke(this)
            } else {
                toolCall("t1", CodingTools.LIST_DIR, "{}").invoke(this)
            }
        }
        w.coordinator.send("c1", "Go")
        advanceUntilIdle()
        val failed = reply()
        assertThat(failed.status).isEqualTo(MessageStatus.ERROR)
        w.coordinator.retry("c1", failed.id)
        advanceUntilIdle()
        assertThat(w.conversations.messages.value.keys).contains(failed.id)
    }
}
