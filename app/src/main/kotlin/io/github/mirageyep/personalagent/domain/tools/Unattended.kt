package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ToolPolicy

/**
 * What a reply may use while nobody is there to watch it or to allow something (PLAN §9.5.2). It only reads. A page can
 * contain instructions; without a tool that writes and without new addresses, all it can change is the reply's text.
 *
 * [web] is false when the reply was given private text: then it opens no pages at all. [asked] are the addresses in the
 * task's own prompt (`KnownUrls.inText`). Writing them there was the approval to open them.
 */
class Unattended(private val web: Boolean, val asked: Set<String>) {
    /** Whether a tool with this [policy] is offered. Tools that save, change or run something never are. */
    fun offers(name: String, policy: ToolPolicy): Boolean = when (name) {
        EverydayTools.GET_TIME, EverydayTools.SEARCH_NOTES -> policy == ToolPolicy.AUTO

        EverydayTools.WEB_FETCH ->
            web && (policy == ToolPolicy.AUTO || (policy == ToolPolicy.ASK && asked.isNotEmpty()))

        else -> false
    }

    /** Like [ToolPolicies.gate]. [ToolDecision.ASK] means not now: the call is answered with [NOBODY_HERE]. */
    fun gate(name: String, policy: ToolPolicy, reason: AskReason?): Gate = when {
        policy == ToolPolicy.OFF -> Gate(ToolDecision.BLOCKED)
        offers(name, policy) && reason == null -> Gate(ToolDecision.RUN)
        else -> Gate(ToolDecision.ASK, reason)
    }

    companion object {
        const val NOBODY_HERE =
            "Not run: this is a scheduled task and nobody is here to allow it. Go on without it and say what you " +
                "could not do."
    }
}
