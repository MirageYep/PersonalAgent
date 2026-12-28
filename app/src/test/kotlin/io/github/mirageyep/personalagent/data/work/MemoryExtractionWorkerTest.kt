package io.github.mirageyep.personalagent.data.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MemoryExtractionWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun factory(world: ChatWorld) = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
            if (workerClassName == MemoryTidyWorker::class.java.name) {
                MemoryTidyWorker(appContext, workerParameters, world.tidier, world.lifeMap)
            } else {
                MemoryExtractionWorker(appContext, workerParameters, world.extractor, world.tidier)
            }
    }

    private fun worker(world: ChatWorld, id: String?, attempt: Int = 0) =
        TestListenableWorkerBuilder<MemoryExtractionWorker>(context)
            .setInputData(workDataOf(MemoryExtractionWorker.KEY_CONVERSATION to id))
            .setRunAttemptCount(attempt)
            .setWorkerFactory(factory(world))
            .build()

    @Test
    fun `learns, then has nothing left to do`() = runTest {
        val world = ChatWorld(this) { currentTime }
        val id = world.coordinator.startConversation("I like tea")
        advanceUntilIdle()
        world.gateway.completion = """{"operations":[{"op":"ADD","type":"PREFERENCE","content":"User likes tea"}]}"""
        assertThat(worker(world, id).doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(world.memories.active.map { it.content }).containsExactly("User likes tea")
        assertThat(worker(world, id).doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(worker(world, "gone").doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(worker(world, null).doWork()).isEqualTo(ListenableWorker.Result.failure())
    }

    @Test
    fun `retries a few times, then waits for the next message`() = runTest {
        val world = ChatWorld(this) { currentTime }
        val id = world.coordinator.startConversation("I like tea")
        advanceUntilIdle()
        world.gateway.completion = null
        assertThat(worker(world, id).doWork()).isEqualTo(ListenableWorker.Result.retry())
        val last = worker(world, id, attempt = MemoryExtractionWorker.MAX_RETRIES)
        assertThat(last.doWork()).isEqualTo(ListenableWorker.Result.failure())
    }

    @Test
    fun `after learning, the weekly run tidies up and tries again a few times`() = runTest {
        testScheduler.advanceTimeBy(1_000)
        val world = ChatWorld(this) { currentTime }
        world.settings.update { it.copy(memoryTidy = true) }
        val id = world.coordinator.startConversation("I like tea")
        advanceUntilIdle()
        world.memories.saveMemory(testMemory("a", "User likes tea", at = 1))
        world.memories.saveMemory(testMemory("b", "User likes tea a lot", at = 2))
        world.gateway.completion = """{"operations":[]}"""
        worker(world, id).doWork()
        assertThat(world.scheduler.tidying).isEqualTo(1)

        fun tidy(attempt: Int = 0) = TestListenableWorkerBuilder<MemoryTidyWorker>(context)
            .setRunAttemptCount(attempt).setWorkerFactory(factory(world)).build()
        world.gateway.completion = null
        assertThat(tidy().doWork()).isEqualTo(ListenableWorker.Result.retry())
        assertThat(tidy(MemoryTidyWorker.MAX_RETRIES).doWork()).isEqualTo(ListenableWorker.Result.failure())
        world.gateway.completion = """{"operations":[{"ids":["k1","k2"],"content":"User likes tea a lot"}]}"""
        val last = tidy()
        assertThat(last.doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(world.memories.active.map { it.id }).containsExactly("b")
        assertThat(world.memories.eventsOfRun(last.id.toString())).hasSize(1)
    }

    @Test
    fun `a newer message restarts the wait and everything can be cancelled`() {
        val config = Configuration.Builder().setExecutor(SynchronousExecutor()).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        val manager = WorkManager.getInstance(context)
        val scheduler = WorkMemoryScheduler(context)
        scheduler.schedule("c1")
        val first = manager.getWorkInfosForUniqueWork("memory:c1").get().single()
        assertThat(first.state).isEqualTo(WorkInfo.State.ENQUEUED)
        assertThat(first.initialDelayMillis).isEqualTo(90_000)
        scheduler.schedule("c1")
        scheduler.schedule("c2")
        val second = manager.getWorkInfosForUniqueWork("memory:c1").get().single()
        assertThat(second.id).isNotEqualTo(first.id)
        scheduler.scheduleTidy()
        val tidy = manager.getWorkInfosForUniqueWork("memory-tidy").get().single()
        assertThat(tidy.tags).contains("memory")
        scheduler.cancelAll()
        val left =
            listOf("memory:c1", "memory:c2", "memory-tidy").flatMap { manager.getWorkInfosForUniqueWork(it).get() }
        assertThat(left.filterNot { it.state.isFinished }).isEmpty()
    }
}
