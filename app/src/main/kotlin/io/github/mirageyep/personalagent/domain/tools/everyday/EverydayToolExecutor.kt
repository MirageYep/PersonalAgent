package io.github.mirageyep.personalagent.domain.tools.everyday

import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolScope

/** The everyday tools (PLAN §9.3.3): no Termux, only Cupcake's own data, the clock and the web. */
class EverydayToolExecutor {
    fun specs(settings: AppSettings, scope: ToolScope): List<ToolSpec> = emptyList()

    suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared =
        Prepared.Invalid(call, ToolOutcome.error("there is no tool named \"${call.name}\"."))
}
