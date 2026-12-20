package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import org.junit.Test

class ToolGateTest {
    private fun gate(
        policy: ToolPolicy,
        granted: Boolean = false,
        kind: ToolKind = ToolKind.WRITE,
        web: Boolean = false,
        forced: AskReason? = null
    ) = ToolPolicies.gate(policy, granted, kind, web, forced)

    @Test
    fun `without reasons the gate is the policy decision`() {
        for (kind in ToolKind.entries) {
            assertThat(gate(ToolPolicy.OFF, kind = kind)).isEqualTo(Gate(ToolDecision.BLOCKED))
            assertThat(gate(ToolPolicy.AUTO, kind = kind)).isEqualTo(Gate(ToolDecision.RUN))
            assertThat(gate(ToolPolicy.ASK, kind = kind)).isEqualTo(Gate(ToolDecision.ASK))
            assertThat(gate(ToolPolicy.ASK, granted = true, kind = kind)).isEqualTo(Gate(ToolDecision.RUN))
        }
    }

    @Test
    fun `web content makes tools that save or change something ask, even when allowed or granted`() {
        for (kind in listOf(ToolKind.WRITE, ToolKind.RUN)) {
            val expected = Gate(ToolDecision.ASK, AskReason.WEB_CONTENT)
            assertThat(gate(ToolPolicy.AUTO, kind = kind, web = true)).isEqualTo(expected)
            assertThat(gate(ToolPolicy.ASK, granted = true, kind = kind, web = true)).isEqualTo(expected)
        }
        // Reading stays as it is, and a plain ASK keeps no reason.
        assertThat(gate(ToolPolicy.AUTO, kind = ToolKind.READ, web = true)).isEqualTo(Gate(ToolDecision.RUN))
        assertThat(gate(ToolPolicy.ASK, web = true)).isEqualTo(Gate(ToolDecision.ASK))
        assertThat(gate(ToolPolicy.OFF, web = true)).isEqualTo(Gate(ToolDecision.BLOCKED))
    }

    @Test
    fun `a reason from the tool wins over grants and over web content`() {
        for (reason in AskReason.entries) {
            val expected = Gate(ToolDecision.ASK, reason)
            assertThat(gate(ToolPolicy.AUTO, kind = ToolKind.READ, forced = reason)).isEqualTo(expected)
            assertThat(gate(ToolPolicy.ASK, granted = true, forced = reason)).isEqualTo(expected)
            assertThat(gate(ToolPolicy.AUTO, web = true, forced = reason)).isEqualTo(expected)
            // Off stays off; a plain ASK asks anyway, and the reason only shows as a risk on the card.
            assertThat(gate(ToolPolicy.OFF, forced = reason)).isEqualTo(Gate(ToolDecision.BLOCKED))
            assertThat(gate(ToolPolicy.ASK, forced = reason)).isEqualTo(Gate(ToolDecision.ASK))
        }
    }
}
