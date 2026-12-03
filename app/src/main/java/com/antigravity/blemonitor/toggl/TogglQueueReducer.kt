package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import java.util.UUID

data class QueueStopOutcome(
    val updatedQueue: List<TogglQueuedOp>,
    val closedLocalEntryDurationSec: Long?
)

/**
 * Pure state-transition functions for the offline-first Toggl operation queue.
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

    /**
     * Reconciles a just-uploaded [uploadedOp] against [queue]. If an offline stop mutated the
     * entry while it was uploading, converts it into a [TogglOpType.STOP_CURRENT] op.
     */
    fun reconcileUploadedOp(
        queue: List<TogglQueuedOp>,
        uploadedOp: TogglQueuedOp,
        replacementOpId: String = UUID.randomUUID().toString()
    ): List<TogglQueuedOp> {
        val idx = queue.indexOfFirst { it.opId == uploadedOp.opId }
        if (idx < 0) return queue
        val existing = queue[idx]
        val next = queue.toMutableList()
        when {
            existing.stopEpochMs == uploadedOp.stopEpochMs -> next.removeAt(idx)
            uploadedOp.stopEpochMs == null && existing.stopEpochMs != null -> {
                next[idx] =
                    TogglQueuedOp(
                        opId = replacementOpId,
                        type = TogglOpType.STOP_CURRENT,
                        workspaceId = existing.workspaceId,
                        stopEpochMs = existing.stopEpochMs
                    )
            }
        }
        return next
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
