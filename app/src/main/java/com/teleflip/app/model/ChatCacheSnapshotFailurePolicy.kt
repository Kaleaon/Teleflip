package com.teleflip.app.model

import java.util.Locale

/**
 * Backoff for chat-cache snapshot writes on a full volume
 * (bug-report triage Dec 24 2026, 02:18 CST). On Joe's Schok both
 * snapshot writers hit ENOSPC seconds apart and each filed its own
 * ERROR report; with the fingerprint left unsaved, every later
 * emission retried the doomed write and reported again. Storage
 * being full is a device condition, not a new bug each time: retry
 * the write at most every [RETRY_INTERVAL_MS] and file at most one
 * report per [REPORT_INTERVAL_MS]. Non-storage failures are not
 * this policy's business and keep reporting as before.
 */
object ChatCacheSnapshotFailurePolicy {
    /** Minimum gap between snapshot attempts after a storage-full failure. */
    const val RETRY_INTERVAL_MS: Long = 15L * 60L * 1000L

    /** Minimum gap between storage-full snapshot error reports. */
    const val REPORT_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L

    /** True when [message] is the OS refusing a write for lack of space. */
    fun isStorageFull(message: String?): Boolean {
        val text = message?.lowercase(Locale.ROOT) ?: return false
        return "enospc" in text || "no space left on device" in text
    }

    /**
     * True when a snapshot attempt may run: never failed storage-full
     * ([lastStorageFullFailureAtMs] == 0), or the retry interval has
     * elapsed. A clock reading before the failure (clock moved back)
     * waits the interval out rather than retrying immediately.
     */
    fun shouldAttempt(
        lastStorageFullFailureAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (lastStorageFullFailureAtMs == 0L) return true
        return nowMs - lastStorageFullFailureAtMs >= RETRY_INTERVAL_MS
    }

    /** True when a storage-full failure may file another error report. */
    fun shouldReport(
        lastStorageFullReportAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (lastStorageFullReportAtMs == 0L) return true
        return nowMs - lastStorageFullReportAtMs >= REPORT_INTERVAL_MS
    }
}
