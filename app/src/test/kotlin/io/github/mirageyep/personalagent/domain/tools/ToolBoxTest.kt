package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.testing.testToolBox
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ToolBoxTest {
    private val box = testToolBox()
    private val all = ToolScope(coding = true, everyday = true, notes = true, memory = true)
    private val workspace = Workspace("~/cupcake")

    private fun names(scope: ToolScope, settings: AppSettings = AppSettings()) = box.specs(settings, scope).map {
        it.name
    }

    @Test
    fun `each set is offered only in its scope, coding first, without the tools that are off`() {
        val everyday =
            listOf(
                EverydayTools.GET_TIME,
                EverydayTools.WEB_FETCH,
                EverydayTools.SEARCH_NOTES,
                EverydayTools.SAVE_NOTE,
                EverydayTools.REMEMBER
            )
        assertThat(names(all)).containsExactlyElementsIn(CodingTools.names + everyday).inOrder()
        assertThat(names(all.copy(coding = false))).containsExactlyElementsIn(everyday).inOrder()
        assertThat(names(all.copy(everyday = false))).containsExactlyElementsIn(CodingTools.names).inOrder()
        assertThat(names(all.copy(coding = false, notes = false)))
            .containsExactly(EverydayTools.GET_TIME, EverydayTools.WEB_FETCH, EverydayTools.REMEMBER).inOrder()
        assertThat(names(all.copy(coding = false, memory = false)))
            .containsExactly(
                EverydayTools.GET_TIME,
                EverydayTools.WEB_FETCH,
                EverydayTools.SEARCH_NOTES,
                EverydayTools.SAVE_NOTE
            ).inOrder()
        val off = AppSettings(toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.OFF))
        assertThat(names(all, off)).doesNotContain(CodingTools.RUN_SHELL)
    }

    @Test
    fun `unknown tools and tools this chat does not offer are refused`() = runTest {
        val context = ToolContext("c1", workspace, 60, offered = setOf(CodingTools.LIST_DIR))
        val unknown = box.prepare(ToolCallRequest("1", "format_disk", "{}"), context) as Prepared.Invalid
        assertThat(unknown.outcome.content).isEqualTo("Error: there is no tool named \"format_disk\".")
        val other = box.prepare(ToolCallRequest("2", CodingTools.RUN_SHELL, "{}"), context) as Prepared.Invalid
        assertThat(other.outcome.content).isEqualTo("Error: run_shell is not available in this chat.")
        val offered = box.prepare(ToolCallRequest("3", CodingTools.LIST_DIR, "{}"), context)
        assertThat(offered).isInstanceOf(Prepared.Ready::class.java)
    }
}
