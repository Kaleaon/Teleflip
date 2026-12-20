package com.teleflip.app.ui

import com.teleflip.app.telegram.DownloadProgress
import com.teleflip.app.telegram.DownloadProgressFormatter

/**
 * Pure-Kotlin state machine for media-viewer download feedback.
 *
 * Maps [DownloadProgress] emissions from `DownloadFlow` into a
 * view-agnostic [ViewerDownloadState] so both `MediaViewerDialog`
 * and `ViewOnceMediaDialog` share identical progress, pause, and
 * retry semantics with plain-JUnit test coverage.
 */
enum class ViewerDownloadPhase {
    IDLE,
    DOWNLOADING,
    PAUSED,
    FAILED,
}

data class ViewerDownloadState(
    val phase: ViewerDownloadPhase,
    val fileId: Int = 0,
    val title: String = "",
    val detail: String = "",
    val byteReadout: String = "",
    val progressPercent: Int = 0,
    val isIndeterminate: Boolean = false,
    val prompt: String = "",
    val centerSoftkeyLabel: String? = null,
    val canRetry: Boolean = false,
)

object MediaViewerDownloadController {
    private const val DEFAULT_ERROR_MESSAGE = "Download failed"
    private const val STARTING_READOUT = "Starting download…"

    /**
     * Maps a single [DownloadProgress] entry (or `null` when absent/cleared)
     * to a [ViewerDownloadState].
     */
    fun stateFor(
        progress: DownloadProgress?,
        mediaLabel: String = "media",
    ): ViewerDownloadState {
        if (progress == null) {
            return ViewerDownloadState(phase = ViewerDownloadPhase.IDLE)
        }
        val percent = DownloadProgressFormatter.percentOf(progress.downloadedBytes, progress.totalBytes)
        val hasByteStats = progress.downloadedBytes > 0L || progress.totalBytes > 0L
        val readout =
            if (hasByteStats) {
                DownloadProgressFormatter.formatDownloadLabel(progress.downloadedBytes, progress.totalBytes)
            } else {
                ""
            }

        return when {
            progress.isFailed ->
                ViewerDownloadState(
                    phase = ViewerDownloadPhase.FAILED,
                    fileId = progress.fileId,
                    title = "Download failed",
                    detail = progress.errorMessage?.trim().orEmpty().ifBlank { DEFAULT_ERROR_MESSAGE },
                    byteReadout = readout,
                    progressPercent = percent,
                    isIndeterminate = false,
                    prompt = "Press OK to retry",
                    centerSoftkeyLabel = "Retry",
                    canRetry = true,
                )

            progress.isPaused ->
                ViewerDownloadState(
                    phase = ViewerDownloadPhase.PAUSED,
                    fileId = progress.fileId,
                    title = "Download paused",
                    detail = "",
                    byteReadout = readout,
                    progressPercent = percent,
                    isIndeterminate = false,
                    prompt = "Press OK to resume",
                    centerSoftkeyLabel = "Resume",
                    canRetry = true,
                )

            progress.isActive ->
                ViewerDownloadState(
                    phase = ViewerDownloadPhase.DOWNLOADING,
                    fileId = progress.fileId,
                    title = "Downloading $mediaLabel…",
                    detail = "",
                    byteReadout = readout.ifBlank { STARTING_READOUT },
                    progressPercent = percent,
                    isIndeterminate = progress.totalBytes <= 0L,
                    prompt = "",
                    centerSoftkeyLabel = null,
                    canRetry = false,
                )

            else -> ViewerDownloadState(phase = ViewerDownloadPhase.IDLE, fileId = progress.fileId)
        }
    }

    /**
     * Resolves the viewer state for [fileId] given the current [progressMap]
     * and whether the media file is already ready on disk.
     */
    fun resolveForFile(
        fileId: Int,
        progressMap: Map<Int, DownloadProgress>,
        isFileReady: Boolean,
        mediaLabel: String = "media",
    ): ViewerDownloadState {
        if (isFileReady) {
            return ViewerDownloadState(phase = ViewerDownloadPhase.IDLE, fileId = fileId)
        }
        val mapped = if (fileId > 0) stateFor(progressMap[fileId], mediaLabel) else ViewerDownloadState(ViewerDownloadPhase.IDLE)
        if (mapped.phase != ViewerDownloadPhase.IDLE) {
            return mapped
        }
        return pendingDownloadState(fileId = fileId, mediaLabel = mediaLabel)
    }

    /** Initial downloading state shown immediately after requesting or retrying a file. */
    fun pendingDownloadState(
        fileId: Int,
        mediaLabel: String = "media",
    ): ViewerDownloadState =
        ViewerDownloadState(
            phase = ViewerDownloadPhase.DOWNLOADING,
            fileId = fileId,
            title = "Downloading $mediaLabel…",
            detail = "",
            byteReadout = STARTING_READOUT,
            progressPercent = 0,
            isIndeterminate = true,
            prompt = "",
            centerSoftkeyLabel = null,
            canRetry = false,
        )
}
