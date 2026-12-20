package io.github.mirageyep.personalagent.domain.tools

import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.tools.coding.CodingToolExecutor
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus

/** Every client tool: the coding set, which runs in Termux, and the everyday set (PLAN §9.3.2). */
class ToolBox(private val coding: CodingToolExecutor, private val everyday: EverydayToolExecutor) : ToolExecutor {
    override fun specs(settings: AppSettings, scope: ToolScope): List<ToolSpec> =
        (if (scope.coding) coding.specs(settings) else emptyList()) +
            if (scope.everyday) everyday.specs(settings, scope) else emptyList()

    override suspend fun status(): ShellStatus = coding.status()

    override suspend fun prepare(call: ToolCallRequest, context: ToolContext): Prepared = when {
        call.name !in ToolCatalog.all -> invalid(call, "there is no tool named \"${call.name}\".")
        call.name !in context.offered -> invalid(call, "${call.name} is not available in this chat.")
        call.name in CodingTools.kinds -> coding.prepare(call, context)
        else -> everyday.prepare(call, context)
    }

    private fun invalid(call: ToolCallRequest, message: String) = Prepared.Invalid(call, ToolOutcome.error(message))
}
