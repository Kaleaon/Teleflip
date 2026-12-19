package com.teleflip.app.ui

import com.teleflip.app.telegram.DownloadProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaViewerDownloadControllerTest {
    @Test
    fun stateFor_nullAndClearedProgress_returnsIdle() {
        val nullState = MediaViewerDownloadController.stateFor(null, "photo")
        assertEquals(ViewerDownloadPhase.IDLE, nullState.phase)
        assertFalse(nullState.canRetry)
        assertNull(nullState.centerSoftkeyLabel)

        val cleared =
            DownloadProgress(
                fileId = 42,
                downloadedBytes = 1024L,
                totalBytes = 1024L,
                isActive = false,
                isPaused = false,
                isFailed = false,
            )
        val clearedState = MediaViewerDownloadController.stateFor(cleared, "photo")
        assertEquals(ViewerDownloadPhase.IDLE, clearedState.phase)
        assertEquals(42, clearedState.fileId)
        assertFalse(clearedState.canRetry)
    }

    @Test
    fun stateFor_activeDownloadWithKnownTotal_formatsBytesAndPercent() {
        val progress =
            DownloadProgress(
                fileId = 10,
                downloadedBytes = 1_258_291L,
                totalBytes = 5_033_165L,
                isActive = true,
            )

        val state = MediaViewerDownloadController.stateFor(progress, "photo")
        assertEquals(ViewerDownloadPhase.DOWNLOADING, state.phase)
        assertEquals(10, state.fileId)
        assertEquals("Downloading photo…", state.title)
        assertEquals("1.2 MB of 4.8 MB · 24%", state.byteReadout)
        assertEquals(24, state.progressPercent)
        assertFalse(state.isIndeterminate)
        assertFalse(state.canRetry)
        assertNull(state.centerSoftkeyLabel)
    }

    @Test
    fun stateFor_activeDownloadWithUnknownTotal_isIndeterminate() {
        val progress =
            DownloadProgress(
                fileId = 11,
                downloadedBytes = 0L,
                totalBytes = 0L,
                isActive = true,
            )

        val state = MediaViewerDownloadController.stateFor(progress, "video/GIF")
        assertEquals(ViewerDownloadPhase.DOWNLOADING, state.phase)
        assertEquals("Downloading video/GIF…", state.title)
        assertEquals("Starting download…", state.byteReadout)
        assertEquals(0, state.progressPercent)
        assertTrue(state.isIndeterminate)
        assertFalse(state.canRetry)
    }

    @Test
    fun stateFor_pausedDownload_showsResumeSoftkeyAndProgress() {
        val progress =
            DownloadProgress(
                fileId = 12,
                downloadedBytes = 2048L,
                totalBytes = 4096L,
                isActive = false,
                isPaused = true,
            )

        val state = MediaViewerDownloadController.stateFor(progress, "photo")
        assertEquals(ViewerDownloadPhase.PAUSED, state.phase)
        assertEquals("Download paused", state.title)
        assertEquals("2.0 KB of 4.0 KB · 50%", state.byteReadout)
        assertEquals(50, state.progressPercent)
        assertFalse(state.isIndeterminate)
        assertEquals("Press OK to resume", state.prompt)
        assertEquals("Resume", state.centerSoftkeyLabel)
        assertTrue(state.canRetry)
    }

    @Test
    fun stateFor_failedDownload_showsErrorReasonRetrySoftkeyAndBytes() {
        val progress =
            DownloadProgress(
                fileId = 13,
                downloadedBytes = 1024L * 1024L,
                totalBytes = 4L * 1024L * 1024L,
                isActive = false,
                isPaused = false,
                isFailed = true,
                errorMessage = "Network connection lost",
            )

        val state = MediaViewerDownloadController.stateFor(progress, "photo")
        assertEquals(ViewerDownloadPhase.FAILED, state.phase)
        assertEquals("Download failed", state.title)
        assertEquals("Network connection lost", state.detail)
        assertEquals("1.0 MB of 4.0 MB · 25%", state.byteReadout)
        assertEquals(25, state.progressPercent)
        assertFalse(state.isIndeterminate)
        assertEquals("Press OK to retry", state.prompt)
        assertEquals("Retry", state.centerSoftkeyLabel)
        assertTrue(state.canRetry)
    }

    @Test
    fun stateFor_failedDownloadWithBlankError_usesFallbackReason() {
        val progress =
            DownloadProgress(
                fileId = 14,
                downloadedBytes = 0L,
                totalBytes = 0L,
                isActive = false,
                isFailed = true,
                errorMessage = "   ",
            )

        val state = MediaViewerDownloadController.stateFor(progress, "view-once media")
        assertEquals(ViewerDownloadPhase.FAILED, state.phase)
        assertEquals("Download failed", state.detail)
        assertEquals("", state.byteReadout)
        assertEquals("Retry", state.centerSoftkeyLabel)
        assertTrue(state.canRetry)
    }

    @Test
    fun resolveForFile_handlesReadyPendingAndActiveTransitions() {
        val failedMap =
            mapOf(
                99 to
                    DownloadProgress(
                        fileId = 99,
                        downloadedBytes = 512L,
                        totalBytes = 1024L,
                        isActive = false,
                        isFailed = true,
                        errorMessage = "Timeout",
                    ),
            )

        val readyState =
            MediaViewerDownloadController.resolveForFile(
                fileId = 99,
                progressMap = failedMap,
                isFileReady = true,
                mediaLabel = "photo",
            )
        assertEquals(ViewerDownloadPhase.IDLE, readyState.phase)

        val pendingState =
            MediaViewerDownloadController.resolveForFile(
                fileId = 99,
                progressMap = emptyMap(),
                isFileReady = false,
                mediaLabel = "photo",
            )
        assertEquals(ViewerDownloadPhase.DOWNLOADING, pendingState.phase)
        assertTrue(pendingState.isIndeterminate)

        val failedState =
            MediaViewerDownloadController.resolveForFile(
                fileId = 99,
                progressMap = failedMap,
                isFileReady = false,
                mediaLabel = "photo",
            )
        assertEquals(ViewerDownloadPhase.FAILED, failedState.phase)
        assertEquals("Timeout", failedState.detail)
        assertEquals("Retry", failedState.centerSoftkeyLabel)
    }
}
