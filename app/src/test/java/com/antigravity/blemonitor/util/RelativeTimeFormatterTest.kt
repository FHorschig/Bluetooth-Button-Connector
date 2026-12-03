package com.antigravity.blemonitor.util

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class RelativeTimeFormatterTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    private val base = 1_700_000_000_000L

    @Test
    fun formatsSeconds() {
        assertEquals("Just now", RelativeTimeFormatter.formatAgo(base, base))
        assertEquals("Just now", RelativeTimeFormatter.formatAgo(base, base + 999L))
        assertEquals("1 second ago", RelativeTimeFormatter.formatAgo(base, base + 1_000L))
        assertEquals("59 seconds ago", RelativeTimeFormatter.formatAgo(base, base + 59_999L))
    }

    @Test
    fun formatsMinutesAndHours() {
        assertEquals("1 minute ago", RelativeTimeFormatter.formatAgo(base, base + 60_000L))
        assertEquals("45 minutes ago", RelativeTimeFormatter.formatAgo(base, base + 45 * 60_000L))
        assertEquals("1 hour ago", RelativeTimeFormatter.formatAgo(base, base + 3_600_000L))
        assertEquals("23 hours ago", RelativeTimeFormatter.formatAgo(base, base + 23 * 3_600_000L))
    }

    @Test
    fun formatsDaysWeeksMonthsAndYears() {
        val day = 86_400_000L
        assertEquals("1 day ago", RelativeTimeFormatter.formatAgo(base, base + 1 * day))
        assertEquals("6 days ago", RelativeTimeFormatter.formatAgo(base, base + 6 * day))
        assertEquals("1 week ago", RelativeTimeFormatter.formatAgo(base, base + 7 * day))
        assertEquals("4 weeks ago", RelativeTimeFormatter.formatAgo(base, base + 29 * day))
        assertEquals("1 month ago", RelativeTimeFormatter.formatAgo(base, base + 30 * day))
        assertEquals("11 months ago", RelativeTimeFormatter.formatAgo(base, base + 350 * day))
        assertEquals("1 year ago", RelativeTimeFormatter.formatAgo(base, base + 365 * day))
        assertEquals("2 years ago", RelativeTimeFormatter.formatAgo(base, base + 730 * day))
    }

    @Test
    fun clampsFutureTimestamps() {
        assertEquals("Just now", RelativeTimeFormatter.formatAgo(base + 5_000L, base))
    }
}
