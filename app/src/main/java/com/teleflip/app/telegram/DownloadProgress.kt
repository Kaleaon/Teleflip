package com.teleflip.app.telegram

import java.util.Locale

/**
 * Download progress surfaced in the chat list (Phase 1.0.6c).
 *
 * Pure Kotlin: no Android imports, so the formatting and throttle rules
 * are covered by plain-JUnit tests. [TelegramManager] owns the flow that
 * carries these values; [com.teleflip.app.ui.MessageAdapter] renders them.
 */
data class DownloadProgress(
    val fileId: Int,
    val downloadedBytes: Long,
    // 0 = unknown
    val totalBytes: Long,
    // false only for the terminal removal emission or failed state
    val isActive: Boolean,
    // true while the download manager has it paused (B8)
    val isPaused: Boolean = false,
    // true when retained after a download error or stall timeout
    val isFailed: Boolean = false,
    val errorMessage: String? = null,
)

object DownloadProgressFormatter {
    /** Longest gap between progress emissions for one file (ms). */
    const val EMIT_THROTTLE_MS = 250L

    /** 0–1023 → "512 B"; KB/MB/GB with 1 decimal, Locale.US. */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.1f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    /** Integer percent floor, clamped 0–100; 0 when the total is unknown. */
    fun percentOf(
        downloadedBytes: Long,
        totalBytes: Long,
    ): Int {
        if (totalBytes <= 0L) return 0
        return ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
    }

    /**
     * "1.2 MB of 4.8 MB · 25%"; total 0 → "1.2 MB downloaded".
     * Downloaded past the total still shows the real figure, percent clamped.
     */
    fun formatDownloadLabel(
        downloadedBytes: Long,
        totalBytes: Long,
    ): String {
        val downloaded = formatBytes(downloadedBytes)
        if (totalBytes <= 0L) return "$downloaded downloaded"
        return "$downloaded of ${formatBytes(totalBytes)} · ${percentOf(downloadedBytes, totalBytes)}%"
    }
}

/**
 * Throttle rule for progress emissions: always emit the first event for a
 * file, emit when the integer percent changes, otherwise at most once per
 * [DownloadProgressFormatter.EMIT_THROTTLE_MS].
 */
fun shouldEmitProgress(
    nowMs: Long,
    lastMs: Long?,
    oldPercent: Int?,
    newPercent: Int,
): Boolean {
    if (lastMs == null || oldPercent == null) return true
    if (newPercent != oldPercent) return true
    return nowMs - lastMs >= DownloadProgressFormatter.EMIT_THROTTLE_MS
}
