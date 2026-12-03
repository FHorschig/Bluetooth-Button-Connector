package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglStartRequest

enum class TogglSyncOutcome {
    SUCCESS,
    RETRY,
    FAILURE
}

/**
 * Pure/injectable FIFO queue drain engine for offline-first Toggl Track sync.
 * Tested 100% offline with a fake [TogglHttpTransport], [TogglQueueStore], and clock.
 */
class TogglSyncEngine(
    private val apiService: TogglApiService = TogglApiService(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun drainQueue(store: TogglQueueStore): TogglSyncOutcome {
        val apiToken = store.getConfig().apiToken
        if (apiToken.isBlank()) {
            store.updateSyncState {
                it.copy(isSyncing = false, lastError = "Toggl API token not configured.")
            }
            return TogglSyncOutcome.FAILURE
        }
        store.updateSyncState { it.copy(isSyncing = true, lastError = null) }
        return drainLoop(store, apiToken)
    }

    private fun drainLoop(
        store: TogglQueueStore,
        apiToken: String
    ): TogglSyncOutcome {
        var syncedCount = 0
        var nextOp = store.peekFirst()
        while (nextOp != null) {
            val failure = processSingleOp(store, apiToken, nextOp)
            if (failure != null) return failure
            syncedCount++
            nextOp = store.peekFirst()
        }
        markSyncSuccess(store, syncedCount)
        return TogglSyncOutcome.SUCCESS
    }

    private fun processSingleOp(
        store: TogglQueueStore,
        apiToken: String,
        op: TogglQueuedOp
    ): TogglSyncOutcome? =
        when (val result = executeOp(apiToken, op)) {
            is TogglApiResult.Success -> {
                store.removeOpIfUnchanged(op)
                null
            }
            is TogglApiResult.RetryableError -> handleRetryable(store, result)
            is TogglApiResult.PermanentError -> handlePermanent(store, op, result)
        }

    private fun handleRetryable(
        store: TogglQueueStore,
        error: TogglApiResult.RetryableError
    ): TogglSyncOutcome {
        store.updateSyncState {
            it.copy(
                isSyncing = false,
                lastError = "Queued (waiting for network): ${error.message}"
            )
        }
        return TogglSyncOutcome.RETRY
    }

    private fun handlePermanent(
        store: TogglQueueStore,
        op: TogglQueuedOp,
        error: TogglApiResult.PermanentError
    ): TogglSyncOutcome {
        if (error.httpCode != 401 && error.httpCode != 403) {
            store.removeOpIfUnchanged(op)
        }
        store.updateSyncState { it.copy(isSyncing = false, lastError = error.message) }
        return TogglSyncOutcome.FAILURE
    }

    private fun markSyncSuccess(
        store: TogglQueueStore,
        syncedCount: Int
    ) {
        val now = clock()
        val label = if (syncedCount == 1) "action" else "actions"
        val message = if (syncedCount > 0) "Synced $syncedCount Toggl $label" else "Up to date"
        store.updateSyncState {
            it.copy(
                isSyncing = false,
                lastSyncEpochMs = now,
                lastError = null,
                lastMessage = message
            )
        }
    }

    private fun executeOp(
        apiToken: String,
        op: TogglQueuedOp
    ): TogglApiResult<Unit> =
        when (op.type) {
            TogglOpType.START_ENTRY -> executeStartEntry(apiToken, op)
            TogglOpType.STOP_CURRENT -> executeStopCurrent(apiToken, op)
        }

    private fun executeStartEntry(
        apiToken: String,
        op: TogglQueuedOp
    ): TogglApiResult<Unit> {
        if (op.stopEpochMs != null) {
            val stopRemote = stopEarlierRemoteIfNeeded(apiToken, op.startEpochMs)
            if (stopRemote !is TogglApiResult.Success) return stopRemote
        }
        val req =
            TogglStartRequest(
                workspaceId = op.workspaceId,
                description = op.description,
                projectId = op.projectId,
                tags = op.tags,
                billable = op.billable,
                startEpochMs = op.startEpochMs,
                stopEpochMs = op.stopEpochMs
            )
        return when (val createRes = apiService.createTimeEntry(apiToken, req)) {
            is TogglApiResult.Success -> TogglApiResult.Success(Unit)
            is TogglApiResult.RetryableError -> createRes
            is TogglApiResult.PermanentError -> createRes
        }
    }

    private fun stopEarlierRemoteIfNeeded(
        apiToken: String,
        cutoffEpochMs: Long
    ): TogglApiResult<Unit> {
        val remote =
            when (val currentRes = apiService.getCurrentTimeEntry(apiToken)) {
                is TogglApiResult.Success -> currentRes.data ?: return TogglApiResult.Success(Unit)
                is TogglApiResult.RetryableError -> return currentRes
                is TogglApiResult.PermanentError -> return currentRes
            }
        if (remote.startEpochMs > cutoffEpochMs) return TogglApiResult.Success(Unit)
        return apiService.stopTimeEntryAt(
            apiToken,
            TogglStopRequest(remote.workspaceId, remote.id, remote.startEpochMs, cutoffEpochMs)
        )
    }

    private fun executeStopCurrent(
        apiToken: String,
        op: TogglQueuedOp
    ): TogglApiResult<Unit> {
        val stopMs = op.stopEpochMs ?: clock()
        val remote =
            when (val currentRes = apiService.getCurrentTimeEntry(apiToken)) {
                is TogglApiResult.Success -> currentRes.data ?: return TogglApiResult.Success(Unit)
                is TogglApiResult.RetryableError -> return currentRes
                is TogglApiResult.PermanentError -> return currentRes
            }
        return apiService.stopTimeEntryAt(
            apiToken,
            TogglStopRequest(remote.workspaceId, remote.id, remote.startEpochMs, stopMs)
        )
    }
}
