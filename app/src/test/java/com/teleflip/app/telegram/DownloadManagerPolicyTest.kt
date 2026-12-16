// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadManagerPolicyTest {
    private fun progress(
        fileId: Int,
        downloaded: Long,
        total: Long,
        isActive: Boolean = true,
        isPaused: Boolean = false,
        isFailed: Boolean = false,
        errorMessage: String? = null,
    ) = DownloadProgress(fileId, downloaded, total, isActive, isPaused, isFailed, errorMessage)

    @Test
    fun rowsSkipInactiveAndNameFromMapWithFallback() {
        val rows =
            DownloadManagerPolicy.rows(
                listOf(
                    progress(1, 10, 100),
                    progress(2, 10, 100, isActive = false),
                    progress(3, 10, 100),
                ),
                mapOf(1 to "  report.pdf  ", 3 to "   "),
            )
        assertEquals(listOf(1, 3), rows.map { it.fileId })
        assertEquals("report.pdf", rows[0].name)
        assertEquals("File #3", rows[1].name)
    }

    @Test
    fun rowsSortRunningLeastCompleteFirstPausedThenFailedLast() {
        val rows =
            DownloadManagerPolicy.rows(
                listOf(
                    progress(1, 90, 100),
                    progress(2, 10, 100),
                    progress(3, 0, 100, isPaused = true),
                    progress(4, 10, 500),
                    progress(5, 50, 100, isActive = false, isFailed = true, errorMessage = "Timeout"),
                ),
                emptyMap(),
            )
        // 10% rows first (larger file ahead), then 90%, paused next, failed last.
        assertEquals(listOf(4, 2, 1, 3, 5), rows.map { it.fileId })
    }

    @Test
    fun labelShowsProgressPausedAndFailedStates() {
        val running =
            DownloadManagerPolicy.rows(
                listOf(progress(1, 512, 1024)),
                mapOf(1 to "song.mp3"),
            ).single()
        assertTrue(running.label().startsWith("⬇ song.mp3"))
        assertTrue(running.label().contains("50%"))
        val paused =
            DownloadManagerPolicy.rows(
                listOf(progress(1, 512, 1024, isPaused = true)),
                mapOf(1 to "song.mp3"),
            ).single()
        assertTrue(paused.label().startsWith("⏸ Paused · song.mp3"))
        val failed =
            DownloadManagerPolicy.rows(
                listOf(progress(2, 0, 1024, isActive = false, isFailed = true, errorMessage = "Connection reset")),
                mapOf(2 to "report.pdf"),
            ).single()
        assertEquals("⚠ Failed · report.pdf\n   Connection reset", failed.label())
        val failedBlankReason =
            DownloadManagerPolicy.rows(
                listOf(progress(3, 0, 1024, isActive = false, isFailed = true, errorMessage = "   ")),
                mapOf(3 to "photo.jpg"),
            ).single()
        assertEquals("⚠ Failed · photo.jpg\n   Download failed", failedBlankReason.label())
    }

    @Test
    fun displayNameCapsLongNames() {
        val long = "a".repeat(60)
        val capped = DownloadManagerPolicy.displayName(7, long)
        assertEquals(DownloadManagerPolicy.MAX_NAME_CHARS, capped.length)
        assertTrue(capped.endsWith("…"))
        assertEquals("File #7", DownloadManagerPolicy.displayName(7, null))
    }

    @Test
    fun summaryAndSettingsLabel() {
        assertEquals("No active downloads", DownloadManagerPolicy.summary(emptyList()))
        assertEquals("⬇ Downloads", DownloadManagerPolicy.settingsLabel(0))
        assertEquals("⬇ Downloads (2 active)", DownloadManagerPolicy.settingsLabel(2))
        assertEquals("⬇ Downloads (3 failed)", DownloadManagerPolicy.settingsLabel(0, 3))
        assertEquals("⬇ Downloads (2 active, 3 failed)", DownloadManagerPolicy.settingsLabel(2, 3))
        val rows =
            DownloadManagerPolicy.rows(
                listOf(progress(1, 512, 1024), progress(2, 512, 1024)),
                emptyMap(),
            )
        assertEquals("2 downloads · 1.0 KB of 2.0 KB · 50%", DownloadManagerPolicy.summary(rows))

        val failedOnly =
            DownloadManagerPolicy.rows(
                listOf(progress(3, 0, 1024, isActive = false, isFailed = true, errorMessage = "Timeout")),
                emptyMap(),
            )
        assertEquals("1 failed", DownloadManagerPolicy.summary(failedOnly))

        val mixed =
            DownloadManagerPolicy.rows(
                listOf(
                    progress(1, 512, 1024),
                    progress(3, 0, 1024, isActive = false, isFailed = true, errorMessage = "Timeout"),
                ),
                emptyMap(),
            )
        assertEquals("1 active · 1 failed", DownloadManagerPolicy.summary(mixed))
    }
}
