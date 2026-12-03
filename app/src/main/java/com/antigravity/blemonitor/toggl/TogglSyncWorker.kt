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
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import java.util.concurrent.TimeUnit

/**
 * Drains the offline-first Toggl operation queue in FIFO order whenever network
 * connectivity is available. Automatically retries transient/offline errors via WorkManager.
 */
class TogglSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = TogglQueueStore.getInstance(applicationContext)
        val config = store.getConfig()
        if (config.apiToken.isBlank()) {
            store.updateSyncState {
                it.copy(isSyncing = false, lastError = "Toggl API token not configured.")
            }
            return Result.failure()
        }

        store.updateSyncState { it.copy(isSyncing = true, lastError = null) }
        var syncedCount = 0

        while (true) {
            val op = store.peekFirst() ?: break
            val outcome = executeOp(config.apiToken, op)
            when (outcome) {
                is TogglApiResult.Success -> {
                    store.removeOpIfUnchanged(op)
                    syncedCount++
                }
                is TogglApiResult.RetryableError -> {
                    store.updateSyncState {
                        it.copy(
                            isSyncing = false,
                            lastError = "Queued (waiting for network): ${outcome.message}"
                        )
                    }
                    return Result.retry()
                }
                is TogglApiResult.PermanentError -> {
                    // Drop malformed/rejected op only if not auth error; on auth error keep queue intact
                    if (outcome.httpCode != 401 && outcome.httpCode != 403) {
                        store.removeOpIfUnchanged(op)
                    }
                    store.updateSyncState {
                        it.copy(
                            isSyncing = false,
                            lastError = outcome.message
                        )
                    }
                    return Result.failure()
                }
            }
        }

        val now = System.currentTimeMillis()
        store.updateSyncState {
            it.copy(
                isSyncing = false,
                lastSyncEpochMs = now,
                lastError = null,
                lastMessage = if (syncedCount > 0) {
                    "Synced $syncedCount Toggl ${if (syncedCount == 1) "action" else "actions"}"
                } else {
                    "Up to date"
                }
            )
        }
        return Result.success()
    }

    private fun executeOp(apiToken: String, op: TogglQueuedOp): TogglApiResult<Unit> {
        return when (op.type) {
            TogglOpType.START_ENTRY -> {
                // If this entry was both started AND stopped while offline, make sure any earlier
                // remote running entry on Toggl's server is also stopped cleanly at op.startEpochMs.
                if (op.stopEpochMs != null) {
                    when (val currentRes = TogglApiClient.getCurrentTimeEntry(apiToken)) {
                        is TogglApiResult.Success -> {
                            val remote = currentRes.data
                            if (remote != null && remote.startEpochMs <= op.startEpochMs) {
                                val stopRes = TogglApiClient.stopTimeEntryAt(
                                    apiToken = apiToken,
                                    workspaceId = remote.workspaceId,
                                    timeEntryId = remote.id,
                                    startEpochMs = remote.startEpochMs,
                                    stopEpochMs = op.startEpochMs
                                )
                                if (stopRes !is TogglApiResult.Success) {
                                    return stopRes
                                }
                            }
                        }
                        is TogglApiResult.RetryableError -> return currentRes
                        is TogglApiResult.PermanentError -> return currentRes
                    }
                }

                when (
                    val createRes = TogglApiClient.createTimeEntry(
                        apiToken = apiToken,
                        workspaceId = op.workspaceId,
                        description = op.description,
                        projectId = op.projectId,
                        tags = op.tags,
                        billable = op.billable,
                        startEpochMs = op.startEpochMs,
                        stopEpochMs = op.stopEpochMs
                    )
                ) {
                    is TogglApiResult.Success -> TogglApiResult.Success(Unit)
                    is TogglApiResult.RetryableError -> createRes
                    is TogglApiResult.PermanentError -> createRes
                }
            }

            TogglOpType.STOP_CURRENT -> {
                val stopMs = op.stopEpochMs ?: System.currentTimeMillis()
                when (val currentRes = TogglApiClient.getCurrentTimeEntry(apiToken)) {
                    is TogglApiResult.Success -> {
                        val remote = currentRes.data ?: return TogglApiResult.Success(Unit)
                        TogglApiClient.stopTimeEntryAt(
                            apiToken = apiToken,
                            workspaceId = remote.workspaceId,
                            timeEntryId = remote.id,
                            startEpochMs = remote.startEpochMs,
                            stopEpochMs = stopMs
                        )
                    }
                    is TogglApiResult.RetryableError -> currentRes
                    is TogglApiResult.PermanentError -> currentRes
                }
            }
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "toggl_sync_queue"

        fun scheduleSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<TogglSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
