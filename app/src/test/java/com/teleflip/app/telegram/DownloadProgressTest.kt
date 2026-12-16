package com.teleflip.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressTest {
    @Test
    fun formatBytesUsesBytesBelowOneKb() {
        assertEquals("0 B", DownloadProgressFormatter.formatBytes(0))
        assertEquals("512 B", DownloadProgressFormatter.formatBytes(512))
        assertEquals("1023 B", DownloadProgressFormatter.formatBytes(1023))
    }

    @Test
    fun formatBytesUsesOneDecimalKbAndMb() {
        assertEquals("1.0 KB", DownloadProgressFormatter.formatBytes(1024))
        assertEquals("1.5 KB", DownloadProgressFormatter.formatBytes(1536))
        assertEquals("1.0 MB", DownloadProgressFormatter.formatBytes(1_048_576))
        assertEquals("4.8 MB", DownloadProgressFormatter.formatBytes(5_033_164))
    }

    @Test
    fun formatDownloadLabelShowsSizesAndPercent() {
        assertEquals(
            "1.2 MB of 4.8 MB · 25%",
            DownloadProgressFormatter.formatDownloadLabel(1_258_291, 5_033_164),
        )
    }

    @Test
    fun formatDownloadLabelFallsBackToBytesOnlyWhenTotalUnknown() {
        assertEquals("1.2 MB downloaded", DownloadProgressFormatter.formatDownloadLabel(1_258_291, 0))
    }

    @Test
    fun formatDownloadLabelClampsPercentPastTotal() {
        assertEquals("5.8 MB of 4.8 MB · 100%", DownloadProgressFormatter.formatDownloadLabel(6_039_797, 5_033_164))
    }

    @Test
    fun percentOfIsZeroWhenTotalUnknown() {
        assertEquals(0, DownloadProgressFormatter.percentOf(1_258_291, 0))
    }

    @Test
    fun shouldEmitProgressAlwaysEmitsFirstEvent() {
        assertTrue(shouldEmitProgress(1_000L, null, null, 0))
    }

    @Test
    fun shouldEmitProgressSuppressesSamePercentInsideWindow() {
        assertFalse(shouldEmitProgress(1_100L, 1_000L, 25, 25))
    }

    @Test
    fun shouldEmitProgressEmitsOnPercentChangeInsideWindow() {
        assertTrue(shouldEmitProgress(1_100L, 1_000L, 25, 26))
    }

    @Test
    fun shouldEmitProgressEmitsSamePercentAfterWindow() {
        assertTrue(shouldEmitProgress(1_250L, 1_000L, 25, 25))
    }

    @Test
    fun downloadProgressDefaultsAndFailedState() {
        val active = DownloadProgress(fileId = 7, downloadedBytes = 512L, totalBytes = 1024L, isActive = true)
        assertFalse(active.isPaused)
        assertFalse(active.isFailed)
        assertEquals(null, active.errorMessage)

        val failed =
            DownloadProgress(
                fileId = 7,
                downloadedBytes = 512L,
                totalBytes = 1024L,
                isActive = false,
                isFailed = true,
                errorMessage = "Network lost",
            )
        assertFalse(failed.isActive)
        assertTrue(failed.isFailed)
        assertEquals("Network lost", failed.errorMessage)
    }
}
