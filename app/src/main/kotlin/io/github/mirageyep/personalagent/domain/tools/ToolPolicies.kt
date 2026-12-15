package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.model.ToolPolicy

enum class ToolDecision { RUN, ASK, BLOCKED }

object ToolPolicies {
    /** OFF never runs; AUTO runs; ASK runs when the user allowed the tool for this thread, and asks otherwise. */
    fun decide(policy: ToolPolicy, grantedInThread: Boolean): ToolDecision = when (policy) {
        ToolPolicy.OFF -> ToolDecision.BLOCKED
        ToolPolicy.AUTO -> ToolDecision.RUN
        ToolPolicy.ASK -> if (grantedInThread) ToolDecision.RUN else ToolDecision.ASK
    }
}
