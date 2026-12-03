package com.antigravity.blemonitor.flic

/**
 * Pure Kotlin helpers for Flic 2 event classification and queued-event timestamp calculation.
 */
object Flic2TimeUtil {

    private const val MAX_QUEUED_AGE_MS = 30L * 24L * 60L * 60L * 1_000L // 30 days sanity bound

    /**
     * Converts Flic 2's relative [eventTimestampMs] into a wall-clock epoch timestamp.
     *
     * When a button was temporarily out of range, Flic 2 queues presses internally and delivers
     * them upon reconnect with `wasQueued = true`. Per flic2lib-android, the event age in ms is
     * `button.readyTimestamp - timestamp`.
     */
    fun resolveEventEpochMs(
        nowEpochMs: Long,
        readyTimestampMs: Long,
        eventTimestampMs: Long,
        wasQueued: Boolean
    ): Long {
        if (!wasQueued) return nowEpochMs
        val ageMs = readyTimestampMs - eventTimestampMs
        if (ageMs <= 0L || ageMs > MAX_QUEUED_AGE_MS) return nowEpochMs
        return (nowEpochMs - ageMs).coerceAtLeast(0L)
    }

    fun formatClickLabel(
        isSingleClick: Boolean,
        isDoubleClick: Boolean,
        isHold: Boolean
    ): String {
        return when {
            isHold -> "Hold"
            isDoubleClick -> "Double Click"
            isSingleClick -> "Single Click"
            else -> "Button Click"
        }
    }

    fun formatUpDownLabel(
        isUp: Boolean,
        isDown: Boolean
    ): String? {
        return when {
            isDown -> "Button Down"
            isUp -> "Button Up"
            else -> null
        }
    }
}
