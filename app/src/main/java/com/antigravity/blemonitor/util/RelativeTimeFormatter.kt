package com.antigravity.blemonitor.util

/**
 * Formats an elapsed duration into human-readable relative time covering
 * seconds, minutes, hours, days, weeks, and months (and years when >= 12 months).
 */
object RelativeTimeFormatter {

    private const val SECOND_MS = 1_000L
    private const val MINUTE_MS = 60L * SECOND_MS
    private const val HOUR_MS = 60L * MINUTE_MS
    private const val DAY_MS = 24L * HOUR_MS
    private const val WEEK_MS = 7L * DAY_MS
    private const val MONTH_MS = 30L * DAY_MS
    private const val YEAR_MS = 365L * DAY_MS

    fun formatAgo(eventEpochMs: Long, nowEpochMs: Long): String {
        val diffMs = (nowEpochMs - eventEpochMs).coerceAtLeast(0L)
        return when {
            diffMs < SECOND_MS -> "Just now"
            diffMs < MINUTE_MS -> formatUnit(diffMs / SECOND_MS, "second")
            diffMs < HOUR_MS -> formatUnit(diffMs / MINUTE_MS, "minute")
            diffMs < DAY_MS -> formatUnit(diffMs / HOUR_MS, "hour")
            diffMs < WEEK_MS -> formatUnit(diffMs / DAY_MS, "day")
            diffMs < MONTH_MS -> formatUnit(diffMs / WEEK_MS, "week")
            diffMs < YEAR_MS -> formatUnit(diffMs / MONTH_MS, "month")
            else -> formatUnit(diffMs / YEAR_MS, "year")
        }
    }

    private fun formatUnit(value: Long, singular: String): String {
        val unit = if (value == 1L) singular else "${singular}s"
        return "$value $unit ago"
    }
}
