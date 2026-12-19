package io.github.mirageyep.personalagent.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.data.termux.TermuxPackage
import io.github.mirageyep.personalagent.data.termux.TermuxResultBus
import io.github.mirageyep.personalagent.data.termux.TermuxShellRunner
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.tools.ToolBox
import io.github.mirageyep.personalagent.domain.tools.ToolExecutor
import io.github.mirageyep.personalagent.domain.tools.coding.CodingToolExecutor
import io.github.mirageyep.personalagent.domain.tools.everyday.EverydayToolExecutor
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

@Module
@InstallIn(SingletonComponent::class)
object ToolBoxModule {
    @Provides
    @Singleton
    fun resultBus(): TermuxResultBus = TermuxResultBus.shared

    @Provides
    @Singleton
    fun codingTools(shell: ShellRunner, ids: IdGenerator, clock: Clock): CodingToolExecutor =
        CodingToolExecutor(shell, ids, clock)

    @Provides
    @Singleton
    fun everydayTools(
        notes: NoteRepository,
        memory: MemoryManager,
        clock: Clock,
        ids: IdGenerator
    ): EverydayToolExecutor = EverydayToolExecutor(notes, memory, clock, ids)

    @Provides
    @Singleton
    fun toolExecutor(coding: CodingToolExecutor, everyday: EverydayToolExecutor): ToolExecutor =
        ToolBox(coding, everyday)
}

/** Replaced in tests by a fake runner (`testing/TestModules.kt`). */
@Module
@InstallIn(SingletonComponent::class)
object ToolsModule {
    @Provides
    @Singleton
    fun shellRunner(
        @ApplicationContext context: Context,
        bus: TermuxResultBus,
        ids: IdGenerator,
        @ApplicationScope scope: CoroutineScope
    ): ShellRunner = TermuxShellRunner(context, TermuxPackage(context), bus, ids, scope)
}
