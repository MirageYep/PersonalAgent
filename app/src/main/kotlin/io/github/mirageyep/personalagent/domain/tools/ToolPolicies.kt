package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy

enum class ToolDecision { RUN, ASK, BLOCKED }

/** A decision, and why a call that would run asks instead. */
data class Gate(val decision: ToolDecision, val reason: AskReason? = null)

object ToolPolicies {
    /** OFF never runs; AUTO runs; ASK runs when the user allowed the tool for this thread, and asks otherwise. */
    fun decide(policy: ToolPolicy, grantedInThread: Boolean): ToolDecision = when (policy) {
        ToolPolicy.OFF -> ToolDecision.BLOCKED
        ToolPolicy.AUTO -> ToolDecision.RUN
        ToolPolicy.ASK -> if (grantedInThread) ToolDecision.RUN else ToolDecision.ASK
    }

    /**
     * [decide], then the reasons that make a call ask anyway: [forced] from the tool itself, or text from the web in
     * the chat before a tool that saves or changes something. A reason overrides AUTO and thread grants.
     */
    fun gate(policy: ToolPolicy, granted: Boolean, kind: ToolKind, webInContext: Boolean, forced: AskReason?): Gate {
        val base = decide(policy, granted)
        if (base != ToolDecision.RUN) return Gate(base)
        val reason = forced ?: AskReason.WEB_CONTENT.takeIf { webInContext && kind != ToolKind.READ }
        return if (reason != null) Gate(ToolDecision.ASK, reason) else Gate(ToolDecision.RUN)
    }
}
