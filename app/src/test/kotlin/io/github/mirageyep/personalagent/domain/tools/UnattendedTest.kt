package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import org.junit.Test

class UnattendedTest {
    private val page = setOf("https://example.com/news")
    private val reads = listOf(EverydayTools.GET_TIME, EverydayTools.SEARCH_NOTES)

    private fun offered(policy: ToolPolicy?, web: Boolean = true, asked: Set<String> = page) =
        Unattended(web, asked).let { alone ->
            ToolCatalog.all.keys.filter { alone.offers(it, policy ?: ToolCatalog.policy(AppSettings(), it)) }
        }

    @Test
    fun `only tools that read Cupcake's own data, the clock and the web are offered`() {
        val all = listOf(EverydayTools.GET_TIME, EverydayTools.WEB_FETCH, EverydayTools.SEARCH_NOTES)
        assertThat(offered(ToolPolicy.AUTO)).containsExactlyElementsIn(all)
        // The defaults: the time and notes on Allow, web pages on Ask.
        assertThat(offered(policy = null)).containsExactlyElementsIn(all)
        assertThat(offered(ToolPolicy.AUTO).map(ToolCatalog::kind).toSet()).containsExactly(ToolKind.READ)
        assertThat(offered(ToolPolicy.OFF)).isEmpty()
    }

    @Test
    fun `web pages need an address in the prompt when they are on Ask, and never open when the web is out`() {
        assertThat(offered(ToolPolicy.ASK)).containsExactly(EverydayTools.WEB_FETCH)
        assertThat(offered(ToolPolicy.ASK, asked = emptySet())).isEmpty()
        assertThat(offered(ToolPolicy.AUTO, asked = emptySet())).contains(EverydayTools.WEB_FETCH)
        for (policy in ToolPolicy.entries) {
            assertThat(offered(policy, web = false)).doesNotContain(EverydayTools.WEB_FETCH)
        }
        assertThat(offered(ToolPolicy.AUTO, web = false)).containsExactlyElementsIn(reads)
    }

    @Test
    fun `a call runs or is answered, and nothing ever waits`() {
        val alone = Unattended(web = true, page)
        for (name in ToolCatalog.all.keys) {
            assertThat(alone.gate(name, ToolPolicy.OFF, null).decision).isEqualTo(ToolDecision.BLOCKED)
            for (policy in listOf(ToolPolicy.ASK, ToolPolicy.AUTO)) {
                val expected = if (alone.offers(name, policy)) ToolDecision.RUN else ToolDecision.ASK
                assertThat(alone.gate(name, policy, null).decision).isEqualTo(expected)
                for (reason in AskReason.entries) {
                    assertThat(alone.gate(name, policy, reason)).isEqualTo(Gate(ToolDecision.ASK, reason))
                }
            }
        }
        assertThat(Unattended(web = false, page).gate(EverydayTools.WEB_FETCH, ToolPolicy.AUTO, null).decision)
            .isEqualTo(ToolDecision.ASK)
    }
}
