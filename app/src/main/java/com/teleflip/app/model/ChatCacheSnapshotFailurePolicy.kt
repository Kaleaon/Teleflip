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
 *
 * Dec 24 2026, 20:19 CST follow-up: the same full SD volume then
 * failed both writers five times in 34 s with only a generic
 * "(I/O error)" suffix — the errno rendering Android gives a
 * tmp-file create on that card — so the message-only ENOSPC check
 * never engaged and every emission reported again. Classification
 * therefore walks the cause chain and also treats that generic
 * I/O rendering as a storage condition: whatever the card's exact
 * errno, retrying and re-reporting on every emission is never the
 * right response to a snapshot write the volume keeps refusing.
 */
object ChatCacheSnapshotFailurePolicy {
    /** Minimum gap between snapshot attempts after a storage-full failure. */
    const val RETRY_INTERVAL_MS: Long = 15L * 60L * 1000L

    /** Minimum gap between storage-full snapshot error reports. */
    const val REPORT_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L

    /** True when [message] is the OS refusing a write for lack of space. */
    fun isStorageFull(message: String?): Boolean {
        val text = message?.lowercase(Locale.ROOT) ?: return false
        return "enospc" in text ||
            "no space left on device" in text ||
            "(i/o error)" in text
    }

    /**
     * True when [error] or any cause under it is a storage-full
     * refusal. The errno text often rides on the wrapped cause
     * (ErrnoException under an IOException), not the top message,
     * so the whole chain is checked. Bounded and cycle-safe: a
     * malformed cause loop must not hang the snapshot writer.
     */
    fun isStorageFull(error: Throwable?): Boolean {
        var current = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (isStorageFull(current.message)) return true
            current = current.cause?.takeIf { it !== current }
            depth++
        }
        return false
    }

    /**
     * One-line "ClassName: message <- caused by ..." rendering of
     * [error] for the error report, so triage sees the errno the
     * top-level message dropped instead of a bare "(I/O error)".
     */
    fun failureDetail(error: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = error
        while (current != null && parts.size < MAX_CAUSE_DEPTH) {
            val name = current.javaClass.simpleName
            val message = current.message
            parts += if (message.isNullOrBlank()) name else "$name: $message"
            current = current.cause?.takeIf { it !== current }
        }
        return parts.joinToString(" <- caused by ")
    }

    private const val MAX_CAUSE_DEPTH = 8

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
