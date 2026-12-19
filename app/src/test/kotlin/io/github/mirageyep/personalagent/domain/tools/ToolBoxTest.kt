package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.testing.testToolBox
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ToolBoxTest {
    private val box = testToolBox()
    private val all = ToolScope(coding = true, everyday = true, notes = true, memory = true)
    private val workspace = Workspace("~/cupcake")

    @Test
    fun `coding tools are offered only in their scope, in order, without the ones that are off`() {
        assertThat(box.specs(AppSettings(), all).map { it.name }).containsExactlyElementsIn(CodingTools.names).inOrder()
        assertThat(box.specs(AppSettings(), all.copy(coding = false))).isEmpty()
        val off = AppSettings(toolPolicies = mapOf(CodingTools.RUN_SHELL to ToolPolicy.OFF))
        assertThat(box.specs(off, all).map { it.name }).doesNotContain(CodingTools.RUN_SHELL)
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
