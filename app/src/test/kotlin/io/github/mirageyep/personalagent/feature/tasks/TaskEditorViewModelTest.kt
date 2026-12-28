package io.github.mirageyep.personalagent.feature.tasks

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.domain.schedule.Repeat
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import io.github.mirageyep.personalagent.testing.testTask
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val now = 1_798_440_000_000
    private lateinit var w: ChatWorld

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.world(vararg tasks: ScheduledTask) {
        w = ChatWorld(backgroundScope) { now }
        w.models.rows.value = listOf(testModel(capabilities = ModelCapabilities(tools = true)))
        w.taskRows.rows.value = tasks.toList()
    }

    private fun editor(id: String? = null, proposal: ScheduledTask? = null) = TaskEditorViewModel(
        id,
        proposal,
        w.taskRows,
        w.tasks,
        w.personas,
        w.models,
        w.providers,
        w.settings,
        w.journal,
        w.alarms,
        w.notifier
    ) { "new" }

    @Test
    fun `a new task needs a name, a prompt and a day`() = runTest(dispatcher) {
        world()
        val vm = editor()
        assertThat(vm.state.value.isNew).isTrue()
        assertThat(vm.state.value.changed).isFalse()
        var saved: Boolean? = null
        vm.save { saved = it }
        vm.setName(" News ")
        assertThat(vm.state.value.result).isNull()
        vm.setPrompt("  ")
        assertThat(vm.state.value.result).isNull()
        vm.setPrompt(" Find good news. ")
        assertThat(vm.state.value.result).isNotNull()
        val days = ScheduleDraft(Repeat.WEEKLY, days = emptySet(), time = LocalTime.of(7, 15))
        vm.setSchedule(days)
        assertThat(vm.state.value.result).isNull()
        vm.save { saved = it }
        assertThat(saved).isNull()
        vm.setSchedule(days.copy(repeat = Repeat.WEEKDAYS))
        vm.save { saved = it }
        assertThat(saved).isFalse()
        val task = w.taskRows.rows.value.single()
        assertThat(task.id).isEqualTo("new")
        assertThat(task.name).isEqualTo("News")
        assertThat(task.prompt).isEqualTo("Find good news.")
        assertThat(task.schedule).isEqualTo("weekly 12345 07:15")
        assertThat(task.enabled).isTrue()
        assertThat(task.createdAt).isEqualTo(now)
        assertThat(w.alarms.alarms).containsKey(AlarmKey(TaskManager.KIND, "new"))
        // A second tap while the page closes.
        w.taskRows.rows.value = emptyList()
        vm.save {}
        assertThat(w.taskRows.rows.value).isEmpty()
    }

    @Test
    fun `the first task asks for notifications when they are off, and no other one does`() = runTest(dispatcher) {
        world()
        w.notifier.allowed = false

        fun save(id: String?): Boolean? {
            var asked: Boolean? = null
            val vm = editor(id)
            vm.setName("News")
            vm.setPrompt("Find some.")
            vm.save { asked = it }
            return asked
        }
        assertThat(save(null)).isTrue()
        assertThat(save("new")).isFalse()
        w.taskRows.rows.value = emptyList()
        w.notifier.allowed = true
        assertThat(save(null)).isFalse()
    }

    @Test
    fun `a change keeps what the last run left, and only changes count as changes`() = runTest(dispatcher) {
        val run = TaskRun(since = 5, lastAt = 5, lastChatId = "c", lastCostUsd = 0.02)
        world(testTask().copy(schedule = "monthly 31 07:30", enabled = false, run = run))
        val vm = editor("task")
        assertThat(vm.state.value.isNew).isFalse()
        assertThat(vm.state.value.schedule.monthDay).isEqualTo(31)
        vm.setName("Other")
        assertThat(vm.state.value.changed).isTrue()
        vm.setName("Morning news")
        assertThat(vm.state.value.changed).isFalse()
        vm.setPersona(w.personas.observePersonas().value.last().id)
        vm.save {}
        val task = w.taskRows.rows.value.single()
        assertThat(task.personaId).isEqualTo(w.personas.observePersonas().value.last().id)
        // Still paused, and the result of its last run can still be opened.
        assertThat(task.enabled).isFalse()
        assertThat(task.run).isEqualTo(run.copy(since = now))
        assertThat(w.alarms.alarms).isEmpty()
    }

    @Test
    fun `there is room for 20 tasks`() = runTest(dispatcher) {
        world(*Array(ScheduledTask.MAX_TASKS) { testTask("t$it") })
        val vm = editor()
        vm.setName("One more")
        vm.setPrompt("Do it.")
        assertThat(vm.state.value.full).isTrue()
        assertThat(vm.state.value.result).isNull()
        assertThat(editor("t3").state.value.result).isNotNull()
        w.taskRows.deleteTask("t7")
        assertThat(vm.state.value.result).isNotNull()
    }

    @Test
    fun `names and prompts end where the limit is`() = runTest(dispatcher) {
        world()
        val vm = editor()
        vm.setName("x".repeat(59) + "🧁")
        vm.setPrompt("y".repeat(5_000))
        assertThat(vm.state.value.draft?.name).isEqualTo("x".repeat(59))
        assertThat(vm.state.value.draft?.prompt).hasLength(4_000)
    }

    @Test
    fun `the editor says what the model that answers can reach`() = runTest(dispatcher) {
        world()
        val plain = testModel("plain", capabilities = ModelCapabilities(tools = false))
        val proxy = testProvider("p2", "Proxy").copy(baseUrl = "https://llm.example.com")
        val far = testModel("far", providerId = "p2", capabilities = ModelCapabilities(tools = true))
        w.providers.rows.value += proxy
        w.models.rows.value += listOf(plain, far)
        val vm = editor()

        fun reach(model: String?): TaskReach {
            vm.setModel(model)
            return vm.state.value.reach
        }
        assertThat(reach(null)).isEqualTo(TaskReach.ALL)
        assertThat(reach("plain")).isEqualTo(TaskReach.NO_TOOLS)
        assertThat(reach("far")).isEqualTo(TaskReach.NO_SEARCH)
        // It is off for every model then, which Settings say.
        w.settings.update { it.copy(webSearch = false) }
        assertThat(reach("far")).isEqualTo(TaskReach.ALL)
        w.settings.update { AppSettings() }
        assertThat(reach(null)).isEqualTo(TaskReach.ALL)
        assertThat(vm.state.value.cost).isNull()
        assertThat(vm.state.value.costUnknown).isFalse()
    }

    @Test
    fun `the cost follows the model, the schedule and what the prompt can open`() = runTest(dispatcher) {
        world()
        w.settings.update { it.copy(webSearch = false) }
        val vm = editor()

        fun most() = vm.state.value.cost!!.to
        assertThat(most()).isWithin(1e-9).of(0.036)
        vm.setPrompt("Sum up https://news.example.org/today")
        assertThat(most()).isWithin(1e-9).of(0.08)
        w.settings.update { it.copy(toolPolicies = mapOf(EverydayTools.WEB_FETCH to ToolPolicy.OFF)) }
        assertThat(most()).isWithin(1e-9).of(0.036)
        w.settings.update { it.copy(webSearch = true) }
        assertThat(most()).isWithin(1e-9).of(0.11)
        vm.setSchedule(ScheduleDraft(Repeat.MONTHLY))
        assertThat(vm.state.value.cost!!.month).isWithin(1e-9).of(0.11)
        w.models.rows.value = listOf(testModel(pricing = null))
        assertThat(vm.state.value.cost).isNull()
        assertThat(vm.state.value.costUnknown).isTrue()
    }

    @Test
    fun `with the week a run costs more and stays off the web`() = runTest(dispatcher) {
        world()
        val vm = editor()
        vm.setPrompt("Look at https://news.example.org/today")
        vm.setWithWeek(true)
        assertThat(vm.state.value.reach).isEqualTo(TaskReach.WEEK)
        assertThat(vm.state.value.cost!!.to).isWithin(1e-9).of(0.048)
        assertThat(vm.state.value.changed).isTrue()
        vm.setName("Week")
        vm.save {}
        assertThat(w.taskRows.rows.value.single().withWeek).isTrue()
    }

    @Test
    fun `a proposal is no change, and it is used until there is a task with its id`() = runTest(dispatcher) {
        world()
        val reflection = testTask(
            ScheduledTask.REFLECTION_ID
        ).copy(personaId = BuiltinPersonas.JOURNAL_ID, withWeek = true)
        val vm = editor(reflection.id, reflection)
        assertThat(vm.state.value.run { Triple(isNew, changed, result) }).isEqualTo(Triple(true, false, reflection))
        assertThat(w.taskRows.rows.value).isEmpty()
        vm.setName("My week")
        vm.save {}
        assertThat(w.taskRows.rows.value.single().id).isEqualTo(reflection.id)
        val again = editor(reflection.id, reflection)
        assertThat(again.state.value.isNew).isFalse()
        assertThat(again.state.value.draft?.name).isEqualTo("My week")
        // A persona that is not there could not be saved.
        w.taskRows.rows.value = emptyList()
        assertThat(editor(reflection.id, reflection.copy(personaId = "gone")).state.value.result?.personaId).isNull()
    }

    @Test
    fun `a level that the model does not take goes back to the default`() = runTest(dispatcher) {
        val high = ReasoningEffort.HIGH
        world(testTask().copy(modelRef = "m1", effort = high))
        w.models.rows.value =
            listOf(
                testModel(),
                testModel("deep", capabilities = ModelCapabilities(reasoning = true, reasoningEfforts = listOf(high)))
            )
        val vm = editor("task")
        assertThat(vm.state.value.draft?.effort).isNull()
        assertThat(vm.state.value.changed).isFalse()
        vm.setModel("deep")
        vm.setEffort(high)
        assertThat(vm.state.value.target.efforts).containsExactly(high)
        vm.setModel("m1")
        assertThat(vm.state.value.draft?.effort).isNull()
    }

    @Test
    fun `a schedule that cannot be read is replaced when the task is saved`() = runTest(dispatcher) {
        world(testTask().copy(schedule = "hourly 5"))
        val vm = editor("task")
        assertThat(vm.state.value.changed).isFalse()
        assertThat(vm.state.value.schedule).isEqualTo(ScheduleDraft())
        vm.save {}
        assertThat(w.taskRows.rows.value.single().schedule).isEqualTo("weekly 1234567 08:00")
    }

    @Test
    fun `exact alarms may be allowed while the editor is open`() = runTest(dispatcher) {
        world()
        w.alarms.exact = false
        val vm = editor()
        assertThat(vm.state.value.exactAlarms).isFalse()
        w.alarms.exact = true
        vm.refresh()
        assertThat(vm.state.value.exactAlarms).isTrue()
    }

    @Test
    fun `in the journal its model decides about the cost, and only a new reflection proposes it`() =
        runTest(dispatcher) {
            world()
            val cheap =
                testModel("cheap", modelId = "cheap", pricing = ModelPricing(inputPerMTok = 0.0, outputPerMTok = 0.0))
            w.models.rows.value += cheap
            val proposal = testTask(ScheduledTask.REFLECTION_ID).copy(inJournal = true)
            assertThat(editor(proposal.id, proposal).state.value.draft?.inJournal).isFalse()

            w.journal.setOn(true, "Journal")
            val chat = checkNotNull(w.journal.open("Journal"))
            w.conversations.updateConversation(chat) { it.copy(modelOverrideRef = "cheap") }
            val vm = editor(proposal.id, proposal)
            assertThat(vm.state.value.journal).isTrue()
            assertThat(vm.state.value.draft?.inJournal).isTrue()
            assertThat(vm.state.value.cost?.to).isEqualTo(0.0)
            vm.setInJournal(false)
            assertThat(vm.state.value.cost!!.to).isGreaterThan(0.0)
        }
}
