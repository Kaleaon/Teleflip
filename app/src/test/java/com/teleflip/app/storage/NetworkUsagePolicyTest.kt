// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class NetworkUsagePolicyTest {
    @Test
    fun buildSummaryAggregatesScopesAndSortsCategoriesDescending() {
        val entries =
            listOf(
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.WIFI,
                    category = NetworkUsageCategory.PHOTOS,
                    sentBytes = 2L * 1024L * 1024L,
                    receivedBytes = 8L * 1024L * 1024L,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.WIFI,
                    category = NetworkUsageCategory.VIDEOS,
                    sentBytes = 5L * 1024L * 1024L,
                    receivedBytes = 25L * 1024L * 1024L,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.MOBILE,
                    category = NetworkUsageCategory.PHOTOS,
                    sentBytes = 1L * 1024L * 1024L,
                    receivedBytes = 3L * 1024L * 1024L,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.MOBILE,
                    category = NetworkUsageCategory.CALLS,
                    sentBytes = 512L * 1024L,
                    receivedBytes = 512L * 1024L,
                    durationSeconds = 125.0,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.ROAMING,
                    category = NetworkUsageCategory.DOCUMENTS,
                    sentBytes = 256L * 1024L,
                    receivedBytes = 768L * 1024L,
                ),
            )

        val summary = NetworkUsagePolicy.buildSummary(sinceDateSeconds = 1_796_083_200, entries = entries)

        assertEquals(46L * 1024L * 1024L, summary.all.totalBytes)
        assertEquals(125.0, summary.all.durationSeconds, 0.001)
        assertEquals(40L * 1024L * 1024L, summary.wifi.totalBytes)
        assertEquals(5L * 1024L * 1024L, summary.mobile.totalBytes)
        assertEquals(125.0, summary.mobile.durationSeconds, 0.001)
        assertEquals(1L * 1024L * 1024L, summary.roaming.totalBytes)
        assertEquals(0L, summary.other.totalBytes)

        assertEquals(
            listOf(
                NetworkUsageScope.ALL,
                NetworkUsageScope.WIFI,
                NetworkUsageScope.MOBILE,
                NetworkUsageScope.ROAMING,
            ),
            summary.visibleScopes().map { it.scope },
        )

        assertEquals(
            listOf(
                NetworkUsageCategory.VIDEOS,
                NetworkUsageCategory.PHOTOS,
                NetworkUsageCategory.CALLS,
                NetworkUsageCategory.DOCUMENTS,
            ),
            summary.all.byCategory.map { it.category },
        )
        assertEquals(14L * 1024L * 1024L, summary.all.byCategory[1].totalBytes)
    }

    @Test
    fun buildSummaryIncludesOtherScopeOnlyWhenNonZeroAndClampsNegatives() {
        val entries =
            listOf(
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.WIFI,
                    category = NetworkUsageCategory.STICKERS,
                    sentBytes = -500L,
                    receivedBytes = -1000L,
                    durationSeconds = -10.0,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.OTHER,
                    category = NetworkUsageCategory.OTHER,
                    sentBytes = 2048L,
                    receivedBytes = 4096L,
                ),
                RawNetworkUsageEntry(
                    scope = NetworkUsageScope.MOBILE,
                    category = NetworkUsageCategory.CALLS,
                    sentBytes = 0L,
                    receivedBytes = 0L,
                    durationSeconds = Double.NaN,
                ),
            )

        val summary = NetworkUsagePolicy.buildSummary(sinceDateSeconds = -42, entries = entries)

        assertEquals(0, summary.sinceDateSeconds)
        assertEquals(0L, summary.wifi.totalBytes)
        assertTrue(summary.wifi.byCategory.isEmpty())
        assertTrue(summary.mobile.byCategory.isEmpty())
        assertEquals(6144L, summary.other.totalBytes)
        assertEquals(5, summary.visibleScopes().size)
        assertEquals(NetworkUsageScope.OTHER, summary.visibleScopes().last().scope)
    }

    @Test
    fun buildSummaryHandlesEmptyEntries() {
        val summary = NetworkUsagePolicy.buildSummary(sinceDateSeconds = 0, entries = emptyList())

        assertEquals(0L, summary.all.totalBytes)
        assertTrue(summary.all.byCategory.isEmpty())
        assertEquals(4, summary.visibleScopes().size)
        assertFalse(summary.visibleScopes().any { it.scope == NetworkUsageScope.OTHER })
    }

    @Test
    fun formattingHelpersFormatBytesDurationAndSinceDate() {
        assertEquals("0 B", NetworkUsagePolicy.formatBytes(-5L))
        assertEquals("512 B", NetworkUsagePolicy.formatBytes(512L))
        assertEquals("1.5 KB", NetworkUsagePolicy.formatBytes(1536L))
        assertEquals("12.5 MB", NetworkUsagePolicy.formatBytes((12.5 * 1024.0 * 1024.0).toLong()))
        assertEquals("2.0 GB", NetworkUsagePolicy.formatBytes(2L * 1024L * 1024L * 1024L))

        assertEquals("0s", NetworkUsagePolicy.formatDuration(-5.0))
        assertEquals("0s", NetworkUsagePolicy.formatDuration(Double.POSITIVE_INFINITY))
        assertEquals("45s", NetworkUsagePolicy.formatDuration(45.0))
        assertEquals("2m 05s", NetworkUsagePolicy.formatDuration(125.0))
        assertEquals("1h 05m", NetworkUsagePolicy.formatDuration(3900.0))

        // 2026-12-01 00:00:00 UTC = 1796083200
        assertEquals(
            "Since Dec 1, 2026",
            NetworkUsagePolicy.formatSinceDate(1_796_083_200, Locale.US, TimeZone.getTimeZone("UTC")),
        )
        assertEquals("", NetworkUsagePolicy.formatSinceDate(0))
        assertEquals("", NetworkUsagePolicy.formatSinceDate(-100))

        val callCategory =
            NetworkCategoryUsage(
                category = NetworkUsageCategory.CALLS,
                sentBytes = 1024L * 1024L,
                receivedBytes = 2L * 1024L * 1024L,
                durationSeconds = 90.0,
            )
        assertEquals("📞 Calls — 3.0 MB", NetworkUsagePolicy.formatCategoryRowTitle(callCategory))
        assertEquals("Sent 1.0 MB · Received 2.0 MB · 1m 30s", NetworkUsagePolicy.formatCategoryRowSubtitle(callCategory))

        val scope =
            NetworkScopeUsage(
                scope = NetworkUsageScope.MOBILE,
                sentBytes = 1024L * 1024L,
                receivedBytes = 2L * 1024L * 1024L,
                durationSeconds = 90.0,
                byCategory = listOf(callCategory),
            )
        assertEquals("Mobile Data — 3.0 MB", NetworkUsagePolicy.formatScopeRowTitle(scope))
        assertEquals("Sent 1.0 MB · Received 2.0 MB · Calls 1m 30s", NetworkUsagePolicy.formatScopeRowSubtitle(scope))
        assertEquals("Network Usage (3.0 MB)", NetworkUsagePolicy.formatOverviewTitle(scope.totalBytes))
    }
}
