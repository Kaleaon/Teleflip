// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.io.File
import kotlin.math.abs

/**
 * Clean-shutdown marker (crash-report port P-06, spec §5.4): the
 * API < 30 fallback for detecting an unclean previous run — Joe's
 * phone is API 27, where the API-30 exit-reasons mechanism does
 * not exist. A marker file `clean_shutdown` in the app files dir
 * is written at app start; a clean exit removes it, so a marker
 * found at the next start means the previous run ended without a
 * clean shutdown (native crash, force-stop, or OS kill — the
 * report says "probable" because the signal cannot tell those
 * apart, and a swipe-away from recents looks unclean too). The
 * marker carries no trace of its own; the queued report attaches
 * the log tail, which is the evidence that exists on API 27.
 *
 * Pure file operations, no Android classes, so the off-Gradle
 * pure suite could cover the logic — the tests drive these
 * functions directly through [AdbReporterMarkerTest]. The
 * decision ([check]) is separated from the filing: this object
 * only says whether a marker report is owed, and the caller
 * ([AdbReporter.inspectPreviousRun]) enqueues it, so no network
 * can fire from here.
 */
object CleanShutdownMarker {
    /** Marker file name inside the app files dir. */
    const val MARKER_FILE_NAME: String = "clean_shutdown"

    /**
     * The marker report's message (spec §3): "probable" on purpose —
     * see the class KDoc.
     */
    const val MARKER_MESSAGE: String =
        "Previous run ended without a clean shutdown (probable native crash, force-stop, or OS kill)"

    /**
     * An API-30 exit report whose exit timestamp is within this
     * window of the marker's mtime covers the same run, so the
     * marker report is suppressed (spec §5.4) — no double-filing
     * for one unclean exit. The window is narrow on purpose: the
     * marker's mtime is the previous run's start, so only an exit
     * within a minute of starting is the same event by this rule;
     * a later exit files both its own exit report and the marker
     * report (bounded by the queue caps and the fingerprint dedup).
     */
    const val SUPPRESSION_WINDOW_MS: Long = 60_000L

    /** The marker file in [filesDir]. */
    fun file(filesDir: File): File = File(filesDir, MARKER_FILE_NAME)

    /**
     * Writes a fresh marker for this run (or refreshes the mtime
     * when one is already there, so a stale marker never
     * survives). Returns false only on an I/O error — the next
     * launch then simply sees no marker. Never throws.
     */
    fun write(filesDir: File): Boolean =
        try {
            val marker = file(filesDir)
            if (marker.exists()) {
                marker.setLastModified(System.currentTimeMillis())
            } else {
                marker.createNewFile()
            }
            true
        } catch (_: Exception) {
            false
        }

    /**
     * Removes the marker: the clean-exit path. Returns true when
     * no marker remains. Never throws.
     */
    fun remove(filesDir: File): Boolean =
        try {
            val marker = file(filesDir)
            !marker.exists() || marker.delete()
        } catch (_: Exception) {
            false
        }

    /**
     * Checks the marker left by the previous run: when one exists
     * it is deleted, and this returns true when a marker CRASH
     * report is owed for it — unless an API-30 exit report
     * already covers the same run (one of
     * [coveringExitTimestamps] within [SUPPRESSION_WINDOW_MS] of
     * the marker's mtime), in which case the marker report is
     * suppressed and this returns false. No marker at all also
     * returns false. The caller files the report (component
     * "SystemExit", [MARKER_MESSAGE]); this function only
     * decides. Never throws.
     */
    fun check(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
    ): Boolean =
        try {
            val marker = file(filesDir)
            if (!marker.exists()) {
                false
            } else {
                val markerTimeMs = marker.lastModified()
                marker.delete()
                coveringExitTimestamps.none { abs(it - markerTimeMs) <= SUPPRESSION_WINDOW_MS }
            }
        } catch (_: Exception) {
            false
        }
}
