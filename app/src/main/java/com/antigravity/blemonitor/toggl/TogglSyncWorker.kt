package com.antigravity.blemonitor.toggl

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Thin WorkManager shell delegating FIFO Toggl queue draining to [TogglSyncEngine].
 */
class TogglSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = TogglQueueStore.getInstance(applicationContext)
        return when (TogglSyncEngine().drainQueue(store)) {
            TogglSyncOutcome.SUCCESS -> Result.success()
            TogglSyncOutcome.RETRY -> Result.retry()
            TogglSyncOutcome.FAILURE -> Result.failure()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "toggl_sync_queue"

        fun scheduleSync(context: Context) {
            val constraints =
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<TogglSyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                    .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
