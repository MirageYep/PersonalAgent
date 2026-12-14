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
            MemoryExtractionWorker(appContext, workerParameters, world.extractor)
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
        scheduler.cancelAll()
        val left = listOf("c1", "c2").flatMap { manager.getWorkInfosForUniqueWork("memory:$it").get() }
        assertThat(left.filterNot { it.state.isFinished }).isEmpty()
    }
}
