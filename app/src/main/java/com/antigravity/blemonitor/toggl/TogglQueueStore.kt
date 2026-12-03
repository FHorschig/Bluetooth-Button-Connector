package com.antigravity.blemonitor.toggl

import android.content.Context
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglSyncState
import com.antigravity.blemonitor.data.TogglWorkspace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class QueueStopOutcome(
    val updatedQueue: List<TogglQueuedOp>,
    val closedLocalEntryDurationSec: Long?
)

/**
 * Pure state-transition functions for the offline-first Toggl operation queue.
 * - Single Press starts a new entry; if an unsynced running entry is already at the tail,
 *   it is closed at the exact new press timestamp so both entries upload cleanly with zero overlap.
 * - Long Press stops the running entry; if an unsynced running entry is at the tail, it is closed
 *   in-place as a completed historical entry; otherwise a STOP_CURRENT op is queued for the server.
 */
object TogglQueueReducer {

    fun applyStart(
        queue: List<TogglQueuedOp>,
        newStartOp: TogglQueuedOp
    ): List<TogglQueuedOp> {
        val next = queue.toMutableList()
        val last = next.lastOrNull()
        if (last != null && last.type == TogglOpType.START_ENTRY && last.stopEpochMs == null) {
            val closedStop = maxOf(last.startEpochMs, newStartOp.startEpochMs)
            next[next.lastIndex] = last.copy(stopEpochMs = closedStop)
        }
        next.add(newStartOp)
        return next
    }

    fun applyStop(
        queue: List<TogglQueuedOp>,
        workspaceId: Long,
        stopEpochMs: Long,
        opId: String = UUID.randomUUID().toString()
    ): QueueStopOutcome {
        val next = queue.toMutableList()
        val last = next.lastOrNull()
        if (last != null && last.type == TogglOpType.START_ENTRY && last.stopEpochMs == null) {
            val closedStop = maxOf(last.startEpochMs, stopEpochMs)
            val durationSec = ((closedStop - last.startEpochMs) / 1_000L).coerceAtLeast(0L)
            next[next.lastIndex] = last.copy(stopEpochMs = closedStop)
            return QueueStopOutcome(next, closedLocalEntryDurationSec = durationSec)
        }

        // Collapse consecutive redundant STOP_CURRENT ops to the earliest stop timestamp
        if (last != null && last.type == TogglOpType.STOP_CURRENT) {
            return QueueStopOutcome(next, closedLocalEntryDurationSec = null)
        }

        next.add(
            TogglQueuedOp(
                opId = opId,
                type = TogglOpType.STOP_CURRENT,
                workspaceId = workspaceId,
                stopEpochMs = stopEpochMs
            )
        )
        return QueueStopOutcome(next, closedLocalEntryDurationSec = null)
    }

    fun formatDurationBrief(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}

/**
 * Thread-safe persistent store for Toggl credentials, cached workspaces/projects,
 * and the offline-first operation queue shared between UI, BroadcastReceiver, and WorkManager.
 */
class TogglQueueStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val configFile = File(appContext.filesDir, "toggl_config_v1.json")
    private val queueFile = File(appContext.filesDir, "toggl_queue_v1.json")
    private val lock = Any()

    private val _config = MutableStateFlow(TogglAccountConfig())
    val config: StateFlow<TogglAccountConfig> = _config.asStateFlow()

    private val _queue = MutableStateFlow<List<TogglQueuedOp>>(emptyList())
    val queue: StateFlow<List<TogglQueuedOp>> = _queue.asStateFlow()

    private val _syncState = MutableStateFlow(TogglSyncState())
    val syncState: StateFlow<TogglSyncState> = _syncState.asStateFlow()

    init {
        synchronized(lock) {
            _config.value = loadConfigLocked()
            _queue.value = loadQueueLocked()
        }
    }

    fun getConfig(): TogglAccountConfig = synchronized(lock) { _config.value }

    fun getQueue(): List<TogglQueuedOp> = synchronized(lock) { _queue.value }

    fun saveConfig(config: TogglAccountConfig) {
        synchronized(lock) {
            _config.value = config
            writeConfigLocked(config)
        }
    }

    fun clearAccount() {
        synchronized(lock) {
            _config.value = TogglAccountConfig()
            runCatching { configFile.delete() }
            _syncState.value = TogglSyncState(lastMessage = "Toggl account disconnected")
        }
    }

    fun enqueueStart(
        workspaceId: Long,
        description: String,
        projectId: Long?,
        tags: List<String>,
        billable: Boolean,
        startEpochMs: Long
    ): TogglQueuedOp {
        val op = TogglQueuedOp(
            opId = UUID.randomUUID().toString(),
            type = TogglOpType.START_ENTRY,
            workspaceId = workspaceId,
            description = description,
            projectId = projectId,
            tags = tags,
            billable = billable,
            startEpochMs = startEpochMs,
            stopEpochMs = null
        )
        synchronized(lock) {
            val updated = TogglQueueReducer.applyStart(_queue.value, op)
            _queue.value = updated
            writeQueueLocked(updated)
            _syncState.value = _syncState.value.copy(
                activeLocalStartEpochMs = startEpochMs,
                activeLocalDescription = description.ifBlank { "Untitled" },
                lastError = null
            )
        }
        return op
    }

    fun enqueueStop(workspaceId: Long, stopEpochMs: Long): Long? {
        synchronized(lock) {
            val outcome = TogglQueueReducer.applyStop(_queue.value, workspaceId, stopEpochMs)
            _queue.value = outcome.updatedQueue
            writeQueueLocked(outcome.updatedQueue)
            val prevStart = _syncState.value.activeLocalStartEpochMs
            val fallbackElapsed = if (outcome.closedLocalEntryDurationSec == null && prevStart != null) {
                ((stopEpochMs - prevStart) / 1_000L).coerceAtLeast(0L)
            } else {
                outcome.closedLocalEntryDurationSec
            }
            _syncState.value = _syncState.value.copy(
                activeLocalStartEpochMs = null,
                activeLocalDescription = null,
                lastError = null
            )
            return fallbackElapsed
        }
    }

    fun peekFirst(): TogglQueuedOp? = synchronized(lock) {
        _queue.value.firstOrNull()
    }

    fun removeOpIfUnchanged(op: TogglQueuedOp) {
        synchronized(lock) {
            val current = _queue.value.toMutableList()
            val idx = current.indexOfFirst { it.opId == op.opId }
            if (idx >= 0) {
                val existing = current[idx]
                // Only remove if an offline Stop/Start didn't mutate this entry while it was uploading!
                if (existing.stopEpochMs == op.stopEpochMs) {
                    current.removeAt(idx)
                } else if (op.stopEpochMs == null && existing.stopEpochMs != null) {
                    // The entry started online, and while uploading the user stopped it!
                    // Convert it to a STOP_CURRENT at the recorded stopEpochMs so the remote entry stops accurately.
                    current[idx] = TogglQueuedOp(
                        opId = UUID.randomUUID().toString(),
                        type = TogglOpType.STOP_CURRENT,
                        workspaceId = existing.workspaceId,
                        stopEpochMs = existing.stopEpochMs
                    )
                }
                _queue.value = current
                writeQueueLocked(current)
            }
        }
    }

    fun clearQueue() {
        synchronized(lock) {
            _queue.value = emptyList()
            runCatching { queueFile.delete() }
            _syncState.value = _syncState.value.copy(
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

    private fun loadConfigLocked(): TogglAccountConfig {
        if (!configFile.exists()) return TogglAccountConfig()
        return try {
            val o = JSONObject(configFile.readText(Charsets.UTF_8))
            val workspaces = mutableListOf<TogglWorkspace>()
            val wsArr = o.optJSONArray("workspaces")
            if (wsArr != null) {
                for (i in 0 until wsArr.length()) {
                    val w = wsArr.optJSONObject(i) ?: continue
                    val id = w.optLong("id", -1L)
                    if (id > 0L) {
                        workspaces.add(TogglWorkspace(id, w.optString("name", "Workspace $id")))
                    }
                }
            }
            val projects = mutableListOf<TogglProject>()
            val pArr = o.optJSONArray("projects")
            if (pArr != null) {
                for (i in 0 until pArr.length()) {
                    val p = pArr.optJSONObject(i) ?: continue
                    val id = p.optLong("id", -1L)
                    val wid = p.optLong("workspaceId", -1L)
                    if (id > 0L) {
                        projects.add(TogglProject(id, wid, p.optString("name", "Project $id")))
                    }
                }
            }
            TogglAccountConfig(
                apiToken = o.optString("apiToken", ""),
                accountEmail = if (o.isNull("accountEmail")) null else o.optString("accountEmail", "").ifBlank { null },
                accountName = if (o.isNull("accountName")) null else o.optString("accountName", "").ifBlank { null },
                defaultWorkspaceId = if (o.isNull("defaultWorkspaceId")) null else o.optLong("defaultWorkspaceId", -1L).takeIf { it > 0L },
                workspaces = workspaces,
                projects = projects
            )
        } catch (_: Exception) {
            TogglAccountConfig()
        }
    }

    private fun writeConfigLocked(c: TogglAccountConfig) {
        try {
            val o = JSONObject()
            o.put("apiToken", c.apiToken)
            o.put("accountEmail", c.accountEmail ?: JSONObject.NULL)
            o.put("accountName", c.accountName ?: JSONObject.NULL)
            o.put("defaultWorkspaceId", c.defaultWorkspaceId ?: JSONObject.NULL)

            val wsArr = JSONArray()
            for (w in c.workspaces) {
                wsArr.put(JSONObject().put("id", w.id).put("name", w.name))
            }
            o.put("workspaces", wsArr)

            val pArr = JSONArray()
            for (p in c.projects) {
                pArr.put(JSONObject().put("id", p.id).put("workspaceId", p.workspaceId).put("name", p.name))
            }
            o.put("projects", pArr)

            atomicWrite(configFile, o.toString())
        } catch (_: Exception) {
            // Ignore transient I/O errors
        }
    }

    private fun loadQueueLocked(): List<TogglQueuedOp> {
        if (!queueFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(queueFile.readText(Charsets.UTF_8))
            val list = ArrayList<TogglQueuedOp>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val opId = o.optString("opId", "")
                if (opId.isBlank()) continue
                val type = runCatching { TogglOpType.valueOf(o.optString("type", "")) }.getOrNull() ?: continue
                val tags = mutableListOf<String>()
                val tagsArr = o.optJSONArray("tags")
                if (tagsArr != null) {
                    for (t in 0 until tagsArr.length()) {
                        val v = tagsArr.optString(t, "")
                        if (v.isNotBlank()) tags.add(v)
                    }
                }
                list.add(
                    TogglQueuedOp(
                        opId = opId,
                        type = type,
                        workspaceId = o.optLong("workspaceId", -1L),
                        description = o.optString("description", ""),
                        projectId = if (o.isNull("projectId")) null else o.optLong("projectId", -1L).takeIf { it > 0L },
                        tags = tags,
                        billable = o.optBoolean("billable", false),
                        startEpochMs = o.optLong("startEpochMs", 0L),
                        stopEpochMs = if (o.isNull("stopEpochMs")) null else o.optLong("stopEpochMs", 0L).takeIf { it > 0L }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeQueueLocked(list: List<TogglQueuedOp>) {
        try {
            val arr = JSONArray()
            for (op in list) {
                val o = JSONObject()
                o.put("opId", op.opId)
                o.put("type", op.type.name)
                o.put("workspaceId", op.workspaceId)
                o.put("description", op.description)
                o.put("projectId", op.projectId ?: JSONObject.NULL)
                o.put("tags", JSONArray(op.tags))
                o.put("billable", op.billable)
                o.put("startEpochMs", op.startEpochMs)
                o.put("stopEpochMs", op.stopEpochMs ?: JSONObject.NULL)
                arr.put(o)
            }
            atomicWrite(queueFile, arr.toString())
        } catch (_: Exception) {
            // Ignore transient I/O errors
        }
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        @Volatile
        private var instance: TogglQueueStore? = null

        fun getInstance(context: Context): TogglQueueStore {
            return instance ?: synchronized(this) {
                instance ?: TogglQueueStore(context).also { instance = it }
            }
        }
    }
}
