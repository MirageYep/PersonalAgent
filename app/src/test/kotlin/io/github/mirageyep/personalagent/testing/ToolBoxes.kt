package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.tools.ToolBox
import io.github.mirageyep.personalagent.domain.tools.coding.CodingToolExecutor
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner

/** Every tool, with a fake shell. */
fun testToolBox(
    shell: ShellRunner = FakeShellRunner(),
    ids: IdGenerator = IdGenerator { "t" },
    clock: Clock = Clock { 0 }
): ToolBox = ToolBox(CodingToolExecutor(shell, ids, clock), EverydayToolExecutor())
