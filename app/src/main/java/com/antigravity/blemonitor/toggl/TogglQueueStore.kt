package com.antigravity.blemonitor.toggl

import android.content.Context
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglStartRequest
import com.antigravity.blemonitor.data.TogglSyncState
import com.antigravity.blemonitor.util.AtomicFileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/**
 * Thread-safe persistent store for Toggl credentials, cached workspaces/projects,
 * and the offline-first operation queue shared between UI, receivers, and WorkManager.
 */
class TogglQueueStore internal constructor(filesDir: File) {
    private val configFile = File(filesDir, "toggl_config_v1.json")
    private val queueFile = File(filesDir, "toggl_queue_v1.json")
    private val lock = Any()

    private val _config = MutableStateFlow(TogglAccountConfig())
    val config: StateFlow<TogglAccountConfig> = _config.asStateFlow()

    private val _queue = MutableStateFlow<List<TogglQueuedOp>>(emptyList())
    val queue: StateFlow<List<TogglQueuedOp>> = _queue.asStateFlow()

    private val _syncState = MutableStateFlow(TogglSyncState())
    val syncState: StateFlow<TogglSyncState> = _syncState.asStateFlow()

    init {
        synchronized(lock) {
            _config.value = AtomicFileStore.readUtf8OrNull(configFile)
                ?.let(TogglJsonCodec::decodeConfig) ?: TogglAccountConfig()
            _queue.value = AtomicFileStore.readUtf8OrNull(queueFile)
                ?.let(TogglJsonCodec::decodeQueue) ?: emptyList()
        }
    }

    fun getConfig(): TogglAccountConfig = synchronized(lock) { _config.value }

    fun getQueue(): List<TogglQueuedOp> = synchronized(lock) { _queue.value }

    fun saveConfig(config: TogglAccountConfig) {
        synchronized(lock) {
            _config.value = config
            AtomicFileStore.writeUtf8(configFile, TogglJsonCodec.encodeConfig(config))
        }
    }

    fun clearAccount() {
        synchronized(lock) {
            _config.value = TogglAccountConfig()
            AtomicFileStore.deleteQuietly(configFile)
            _syncState.value = TogglSyncState(lastMessage = "Toggl account disconnected")
        }
    }

    fun enqueueStart(request: TogglStartRequest): TogglQueuedOp {
        val op = buildStartOp(request)
        synchronized(lock) {
            val updated = TogglQueueReducer.applyStart(_queue.value, op)
            _queue.value = updated
            AtomicFileStore.writeUtf8(queueFile, TogglJsonCodec.encodeQueue(updated))
            _syncState.value =
                _syncState.value.copy(
                    activeLocalStartEpochMs = request.startEpochMs,
                    activeLocalDescription = request.description.ifBlank { "Untitled" },
                    lastError = null
                )
        }
        return op
    }

    private fun buildStartOp(request: TogglStartRequest): TogglQueuedOp =
        TogglQueuedOp(
            opId = UUID.randomUUID().toString(),
            type = TogglOpType.START_ENTRY,
            workspaceId = request.workspaceId,
            description = request.description,
            projectId = request.projectId,
            tags = request.tags,
            billable = request.billable,
            startEpochMs = request.startEpochMs,
            stopEpochMs = null
        )

    fun enqueueStop(
        workspaceId: Long,
        stopEpochMs: Long
    ): Long? {
        synchronized(lock) {
            val outcome = TogglQueueReducer.applyStop(_queue.value, workspaceId, stopEpochMs)
            _queue.value = outcome.updatedQueue
            AtomicFileStore.writeUtf8(queueFile, TogglJsonCodec.encodeQueue(outcome.updatedQueue))
            val prevStart = _syncState.value.activeLocalStartEpochMs
            val elapsed =
                outcome.closedLocalEntryDurationSec
                    ?: prevStart?.let { ((stopEpochMs - it) / 1_000L).coerceAtLeast(0L) }
            _syncState.value =
                _syncState.value.copy(
                    activeLocalStartEpochMs = null,
                    activeLocalDescription = null,
                    lastError = null
                )
            return elapsed
        }
    }

    fun peekFirst(): TogglQueuedOp? = synchronized(lock) { _queue.value.firstOrNull() }

    fun removeOpIfUnchanged(op: TogglQueuedOp) {
        synchronized(lock) {
            val updated = TogglQueueReducer.reconcileUploadedOp(_queue.value, op)
            if (updated !== _queue.value) {
                _queue.value = updated
                AtomicFileStore.writeUtf8(queueFile, TogglJsonCodec.encodeQueue(updated))
            }
        }
    }

    fun clearQueue() {
        synchronized(lock) {
            _queue.value = emptyList()
            AtomicFileStore.deleteQuietly(queueFile)
            _syncState.value =
                _syncState.value.copy(
                    isSyncing = false,
                    lastMessage = "Pending queue cleared",
                    lastError = null
                )
        }
    }

    fun updateSyncState(transform: (TogglSyncState) -> TogglSyncState) {
        synchronized(lock) {
            _syncState.value = transform(_syncState.value)
        }
    }

    companion object {
        @Volatile
        private var instance: TogglQueueStore? = null

        fun getInstance(context: Context): TogglQueueStore {
            return instance ?: synchronized(this) {
                instance ?: TogglQueueStore(context.applicationContext.filesDir)
                    .also { instance = it }
            }
        }
    }
}
