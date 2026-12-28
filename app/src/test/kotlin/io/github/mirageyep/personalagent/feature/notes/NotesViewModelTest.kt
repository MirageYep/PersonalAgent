package io.github.mirageyep.personalagent.feature.notes

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import io.github.mirageyep.personalagent.testing.MemNotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class NotesViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val notes = MemNotes()
    private var now = 1_000L
    private var next = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel() = NotesViewModel(notes, { now }, { "id${next++}" }, dispatcher).also { vm ->
        backgroundScope.launch { vm.data.collect {} }
    }

    @Test
    fun `a note without a title takes one from its text, and an empty one is not saved`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.save(null, "  ", "Buy milk and eggs\nfor Sunday")
        vm.save(null, "", " \n ")
        val saved = notes.rows.value.values.single()
        assertThat(saved.title).isEqualTo(EverydayToolExecutor.titleOf("Buy milk and eggs\nfor Sunday"))
        assertThat(saved.title).isNotEmpty()
        assertThat(saved.createdAt to saved.updatedAt).isEqualTo(1_000L to 1_000L)
        assertThat(vm.data.value.any).isTrue()
    }

    @Test
    fun `editing keeps where the note came from`() = runTest(dispatcher) {
        notes.rows.value = mapOf("n1" to Note("n1", "Old", "Body", "c1", "m1", 5, 5))
        val vm = viewModel()
        now = 9
        vm.save("n1", "  New   title ", "New body")
        assertThat(notes.rows.value.getValue("n1")).isEqualTo(Note("n1", "New title", "New body", "c1", "m1", 5, 9))
    }

    @Test
    fun `search narrows the list, and a deleted note can come back`() = runTest(dispatcher) {
        notes.rows.value =
            mapOf(
                "n1" to Note("n1", "Packing list", "Passport", createdAt = 1, updatedAt = 2),
                "n2" to Note("n2", "Boiler", "Serviced in October", createdAt = 1, updatedAt = 1)
            )
        val vm = viewModel()
        assertThat(vm.data.value.notes.map { it.id }).containsExactly("n1", "n2").inOrder()
        vm.search("pack")
        assertThat(vm.data.value.notes.map { it.id }).containsExactly("n1")
        var deleted: Note? = null
        vm.delete("n1") { deleted = it }
        assertThat(vm.data.value.notes).isEmpty()
        assertThat(vm.data.value.any).isTrue()
        vm.restore(deleted!!)
        assertThat(vm.data.value.notes.map { it.id }).containsExactly("n1")
    }
}
