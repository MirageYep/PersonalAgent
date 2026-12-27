package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.tools.ToolBox
import io.github.mirageyep.personalagent.domain.tools.coding.CodingToolExecutor
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.web.WebPageCache
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher

/** Every tool, with a fake shell and in-memory notes and memories unless given. */
fun testToolBox(
    shell: ShellRunner = FakeShellRunner(),
    ids: IdGenerator = IdGenerator { "t" },
    clock: Clock = Clock { 0 },
    notes: NoteRepository = MemNotes(),
    memory: MemoryManager = MemoryManager(MemMemories(), MemConversations(), FakeMemoryScheduler(), clock, ids),
    web: WebPageFetcher = FakeWebPageFetcher(),
    reminders: RemindersManager =
        RemindersManager(
            MemReminders(),
            FakeAlarmScheduler(),
            FakeNotifier(),
            MemConversations(),
            MemProfile(),
            clock,
            ids
        )
): ToolBox = ToolBox(
    CodingToolExecutor(shell, ids, clock),
    EverydayToolExecutor(notes, memory, reminders, web, WebPageCache(clock), clock, ids)
)
