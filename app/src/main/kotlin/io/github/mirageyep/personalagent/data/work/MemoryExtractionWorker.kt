package io.github.mirageyep.personalagent.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor
import io.github.mirageyep.personalagent.domain.memory.MemoryScheduler
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Learns from one quiet thread. */
@HiltWorker
class MemoryExtractionWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val extractor: MemoryExtractor,
    private val tidier: MemoryTidier
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_CONVERSATION) ?: return Result.failure()
        val outcome = extractor.run(id)
        if (outcome != MemoryExtractor.Outcome.RETRY) tidier.afterLearning()
        return when (outcome) {
            MemoryExtractor.Outcome.DONE, MemoryExtractor.Outcome.SKIPPED -> Result.success()
            MemoryExtractor.Outcome.RETRY -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            MemoryExtractor.Outcome.FAILED -> Result.failure()
        }
    }

    companion object {
        const val KEY_CONVERSATION = "conversation"
        const val MAX_RETRIES = 4
    }
}

class WorkMemoryScheduler
@Inject
constructor(@param:ApplicationContext private val context: Context) :
    MemoryScheduler {
    /**
     * No network constraint: WorkManager only counts validated internet access, which a phone that talks to a model on
     * the local network may not have. Without any connection the run fails cheaply and is retried with a delay.
     */
    override fun schedule(conversationId: String) {
        val request =
            OneTimeWorkRequestBuilder<MemoryExtractionWorker>()
                .setInputData(workDataOf(MemoryExtractionWorker.KEY_CONVERSATION to conversationId))
                .setInitialDelay(QUIET_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("$TAG:$conversationId", ExistingWorkPolicy.REPLACE, request)
    }

    override fun scheduleTidy() {
        val request =
            OneTimeWorkRequestBuilder<MemoryTidyWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, TIDY_BACKOFF_MINUTES, TimeUnit.MINUTES)
                .addTag(TAG)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(TIDY, ExistingWorkPolicy.KEEP, request)
    }

    override fun cancelAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }

    private companion object {
        const val TAG = "memory"
        const val TIDY = "memory-tidy"
        const val TIDY_BACKOFF_MINUTES = 10L
        const val QUIET_SECONDS = 90L
        const val BACKOFF_SECONDS = 60L
    }
}
