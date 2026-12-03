package com.antigravity.blemonitor.util

import java.util.Locale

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

    private val UNITS =
        listOf(
            YEAR_MS to "year",
            MONTH_MS to "month",
            WEEK_MS to "week",
            DAY_MS to "day",
            HOUR_MS to "hour",
            MINUTE_MS to "minute",
            SECOND_MS to "second"
        )

    fun formatAgo(
        eventEpochMs: Long,
        nowEpochMs: Long
    ): String {
        val diffMs = (nowEpochMs - eventEpochMs).coerceAtLeast(0L)
        val unit =
            UNITS.firstOrNull { (threshold, _) -> diffMs >= threshold }
                ?: return "Just now"
        return formatUnit(diffMs / unit.first, unit.second)
    }

    private fun formatUnit(
        value: Long,
        singular: String
    ): String {
        val label = if (value == 1L) singular else "${singular}s"
        return String.format(Locale.US, "%d %s ago", value, label)
    }
}
