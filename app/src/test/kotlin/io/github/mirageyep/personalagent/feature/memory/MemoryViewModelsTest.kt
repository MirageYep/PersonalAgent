package io.github.mirageyep.personalagent.feature.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.memory.DeletedMemory
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.memory.MemoryMerge
import io.github.mirageyep.personalagent.domain.memory.MemoryOp
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorViewModel
import io.github.mirageyep.personalagent.feature.personas.PersonasViewModel
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.FakeMemoryScheduler
import io.github.mirageyep.personalagent.testing.MemConversations
import io.github.mirageyep.personalagent.testing.MemLifeMap
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryViewModelsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val settings = MemSettings()
    private val memories =
        MemMemories(
            testMemory("a", "User lives in Berlin", at = 1),
            testMemory("b", "Answer briefly", MemoryType.INSTRUCTION, at = 2),
            testMemory("old", "User had a cat", status = MemoryStatus.ARCHIVED)
        )
    private var next = 0
    private var now = 10L
    private val manager =
        MemoryManager(memories, MemConversations(), FakeMemoryScheduler(), { now }, { "n${next++}" })

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.memoryViewModel() = MemoryViewModel(memories, MemLifeMap(), manager, {
        now
    }, dispatcher).also { vm ->
        backgroundScope.launch { vm.data.collect {} }
    }

    @Test
    fun `filters, archives, deletes and restores`() = runTest(dispatcher) {
        val vm = memoryViewModel()

        fun shown() = vm.data.value.shown.map { it.id }
        assertThat(shown()).containsExactly("b", "a").inOrder()
        vm.setFilter(MemoryFilter(query = " berlin "))
        assertThat(shown()).containsExactly("a")
        vm.setFilter(MemoryFilter(query = "BRIEF"))
        assertThat(shown()).containsExactly("b")
        vm.setFilter(MemoryFilter(archived = true))
        assertThat(shown()).containsExactly("old")
        vm.setArchived("old", false) // the last archived one: back to the list
        assertThat(shown()).containsExactly("b", "a", "old")
        var deleted: DeletedMemory? = null
        vm.delete("a") { deleted = it }
        assertThat(shown()).doesNotContain("a")
        vm.restore(deleted!!)
        assertThat(shown()).contains("a")
        vm.setPinned("a", true)
        assertThat(shown().first()).isEqualTo("a")
    }

    @Test
    fun `a proposed change shows what it replaces`() = runTest(dispatcher) {
        val vm = memoryViewModel()
        manager.apply(listOf(MemoryOp.Update("a", "User lives in Lyon")), MemoryReviewMode.ASK, "c")
        val (proposal, replaces) = vm.data.value.review.single()
        assertThat(proposal.content to replaces).isEqualTo("User lives in Lyon" to listOf("User lives in Berlin"))
        vm.approve(proposal.id)
        assertThat(vm.data.value.review).isEmpty()
        assertThat(vm.data.value.shown.map { it.content }).containsExactly("User lives in Lyon", "Answer briefly")
    }

    @Test
    fun `the last run can be undone for a week`() = runTest(dispatcher) {
        memories.saveMemory(testMemory("c", "User moved to Lyon", at = 5))
        val vm = memoryViewModel()
        val merge = MemoryMerge(listOf("a", "c"), "User moved to Lyon")
        manager.merge(listOf(merge), memories.active, MemoryReviewMode.AUTO, "run")
        val run = vm.data.value.tidied!!
        val change = run.changes.single()
        assertThat(change.memory.content to change.replaced.map { it.content })
            .isEqualTo("User moved to Lyon" to listOf("User lives in Berlin"))
        now += 7 * 86_400_000L
        vm.setFilter(MemoryFilter(query = "Lyon"))
        assertThat(vm.data.value.tidied).isNull()
        now = 11
        vm.setFilter(MemoryFilter())
        var kept = 0
        vm.undoRun(run.id, change.memory.id) { kept = it }
        assertThat(kept).isEqualTo(0)
        assertThat(vm.data.value.tidied).isNull()
        assertThat(vm.data.value.shown.map { it.id }).containsExactly("a", "b", "c")
    }

    @Test
    fun `settings are saved and the export leaves out rejected memories`() = runTest(dispatcher) {
        memories.saveMemory(testMemory("no", "Never mind", status = MemoryStatus.REJECTED))
        val w = ChatWorld(backgroundScope) { now }
        val vm =
            MemorySettingsViewModel(settings, memories, manager, w.tidier, w.lifePages, w.costs, w.models, w.providers)
        vm.setAsk(true)
        vm.setBudget(1_000_000)
        vm.setTidyWeekly(true)
        assertThat(settings.settings.value.memoryTidy).isTrue()
        assertThat(settings.settings.value.memoryReviewMode).isEqualTo(MemoryReviewMode.ASK)
        assertThat(settings.settings.value.memoryBudgetTokens).isLessThan(10_000)
        var text = ""
        vm.export { _, t -> text = t }
        assertThat(text).contains("User lives in Berlin")
        assertThat(text).contains("User had a cat")
        assertThat(text).doesNotContain("Never mind")
        vm.forgetEverything {}
        assertThat(memories.rows.value).isEmpty()
    }

    @Test
    fun `a new time zone in About you moves the alarms, other changes do not`() = runTest(dispatcher) {
        val profile = MemProfile(UserProfile(timeZoneId = "Asia/Shanghai"))
        var moved = 0
        val alarms =
            object : AlarmHandler {
                override val kind = "test"

                override suspend fun onAlarm(id: String) = Unit

                override suspend fun rescheduleAll() {
                    // The new zone is saved by then.
                    assertThat(profile.profile.value.timeZoneId).isEqualTo("Europe/Berlin")
                    moved++
                }

                override suspend fun cancelAll() = Unit
            }
        val vm = ProfileViewModel(profile, setOf(alarms))
        fun about() = vm.profile.value!!
        vm.change(about().copy(preferredName = "Alex"))
        assertThat(moved).isEqualTo(0)
        vm.change(about().copy(timeZoneId = "Europe/Berlin"))
        assertThat(moved).isEqualTo(1)
        vm.change(about().copy(location = "Lyon"))
        assertThat(moved).isEqualTo(1)
        assertThat(profile.profile.value)
            .isEqualTo(UserProfile(preferredName = "Alex", location = "Lyon", timeZoneId = "Europe/Berlin"))
    }

    @Test
    fun `personas can be copied, edited and deleted, and the default falls back`() = runTest(dispatcher) {
        val personas = MemPersonas(BuiltinPersonas.all(0))
        val vm = PersonasViewModel(personas, settings, { 10 }, { "new" })
        backgroundScope.launch { vm.data.collect {} }
        val builtin = vm.data.value.defaultId
        assertThat(builtin).isEqualTo(BuiltinPersonas.COMPANION_ID)
        var created = ""
        vm.duplicate(BuiltinPersonas.COACH_ID, { "$it copy" }) { created = it }
        assertThat(created).isEqualTo("new")

        val editor =
            PersonaEditorViewModel("new", personas, MemModels(testModel()), MemProviders(testProvider()), {
                11
            }, { "x" })
        assertThat(editor.state.value.changed).isFalse()
        assertThat(editor.state.value.models.map { it.ref }).containsExactly("m1")
        editor.change { it.copy(name = "  ") }
        assertThat(editor.state.value.canSave).isFalse()
        editor.change { it.copy(name = " 🦊 Fox ", glyph = " ", greeting = " ") }
        var saved = false
        editor.save { saved = true }
        assertThat(saved).isTrue()
        val fox = personas.getPersona("new")!!
        assertThat(Triple(fox.name, fox.glyph, fox.greeting)).isEqualTo(Triple("🦊 Fox", "🦊", null))
        assertThat(fox.isBuiltin).isFalse()

        vm.setDefault("new")
        assertThat(vm.data.value.defaultId).isEqualTo("new")
        vm.delete("new")
        assertThat(vm.data.value.defaultId).isEqualTo(builtin)
        assertThat(personas.observePersonas().first()).hasSize(BuiltinPersonas.all(0).size)
    }
}
