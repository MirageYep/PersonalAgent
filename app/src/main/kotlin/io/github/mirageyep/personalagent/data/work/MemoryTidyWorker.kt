package io.github.mirageyep.personalagent.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.mirageyep.personalagent.domain.memory.LifeMapWriter
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier

/** The weekly run of tidying up memories. WorkManager keeps it for later attempts, also across a restart. */
@HiltWorker
class MemoryTidyWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val tidier: MemoryTidier,
    private val lifeMap: LifeMapWriter
) : CoroutineWorker(context, params) {
    // The id is the same for every attempt.
    override suspend fun doWork(): Result = when (tidier.run(id.toString())) {
        MemoryExtractor.Outcome.DONE -> {
            lifeMap.afterTidying()
            Result.success()
        }

        MemoryExtractor.Outcome.SKIPPED -> Result.success()

        MemoryExtractor.Outcome.RETRY -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()

        MemoryExtractor.Outcome.FAILED -> Result.failure()
    }

    companion object {
        const val MAX_RETRIES = 3
    }
}
