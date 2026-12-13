// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.io.File
import java.time.Instant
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
 * apart, and a swipe-away from recents looks unclean too).
 *
 * The marker also records the run's last lifecycle state
 * ([recordState]: foreground / background / activity-destroyed,
 * with the screen name and a timestamp; Dec 13, 2026, after two
 * 1.1.7 SystemExit deaths could not be told apart from Android Go
 * background LMK reclaim). A marker last seen in the background
 * long before the next launch points at reclaim/force-stop; one
 * last seen in the foreground points at a foreground death. The
 * state is diagnostics only — it never changes whether a report
 * is owed. Legacy empty markers (pre-state builds) read as
 * [STATE_UNKNOWN].
 *
 * Pure file operations, no Android classes, so the off-Gradle
 * pure suite could cover the logic — the tests drive these
 * functions directly through [AdbReporterMarkerTest]. The
 * decision ([inspect]) is separated from the filing: this object
 * only says whether a marker report is owed and what the marker
 * last recorded, and the caller
 * ([AdbReporter.inspectPreviousRun]) enqueues it, so no network
 * can fire from here.
 */
object CleanShutdownMarker {
    /** Marker file name inside the app files dir. */
    const val MARKER_FILE_NAME: String = "clean_shutdown"

    /**
     * The marker report's message (spec §3): "probable" on purpose —
     * see the class KDoc. [messageFor] appends the recorded state.
     */
    const val MARKER_MESSAGE: String =
        "Previous run ended without a clean shutdown (probable native crash, force-stop, or OS kill)"

    /** Lifecycle states the marker can record. */
    const val STATE_STARTED: String = "started"
    const val STATE_FOREGROUND: String = "foreground"
    const val STATE_BACKGROUND: String = "background"
    const val STATE_ACTIVITY_DESTROYED: String = "activity-destroyed"
    const val STATE_UNKNOWN: String = "unknown"

    /**
     * An API-30 exit report whose exit timestamp is within this
     * window of the marker's run start covers the same run, so the
     * marker report is suppressed (spec §5.4) — no double-filing
     * for one unclean exit. The window is narrow on purpose: only
     * an exit within a minute of starting is the same event by
     * this rule; a later exit files both its own exit report and
     * the marker report (bounded by the queue caps and the
     * fingerprint dedup).
     */
    const val SUPPRESSION_WINDOW_MS: Long = 60_000L

    /** What a found marker recorded about the previous run. */
    data class Finding(
        /** True when a marker CRASH report is owed. */
        val reportOwed: Boolean,
        /** Last recorded lifecycle state, or [STATE_UNKNOWN]. */
        val lastState: String,
        /** When that state was recorded, epoch ms; 0 when unknown. */
        val lastStateAtMs: Long,
        /** Screen name at the last state record, when recorded. */
        val lastScreen: String?,
        /** When the previous run started, epoch ms; 0 when unknown. */
        val startedAtMs: Long,
    )

    /** The marker file in [filesDir]. */
    fun file(filesDir: File): File = File(filesDir, MARKER_FILE_NAME)

    /**
     * Writes a fresh marker for this run, recording
     * [STATE_STARTED] and the start time (a stale marker from a
     * previous run is overwritten, never survives). Returns false
     * only on an I/O error — the next launch then simply sees no
     * marker. Never throws.
     */
    fun write(
        filesDir: File,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean =
        try {
            writeMarker(file(filesDir), STATE_STARTED, nowMs, null, nowMs)
            true
        } catch (_: Exception) {
            false
        }

    /**
     * Records a lifecycle transition in the existing marker,
     * preserving the run's start time. A missing marker is NOT
     * recreated: after a clean exit removed it, a late lifecycle
     * callback must not resurrect a false unclean-shutdown signal.
     * Returns false when no marker exists or on an I/O error.
     * Never throws.
     */
    fun recordState(
        filesDir: File,
        state: String,
        screen: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean =
        try {
            val marker = file(filesDir)
            if (!marker.exists()) {
                false
            } else {
                val startedAtMs = parse(marker).startedAtMs.takeIf { it > 0L } ?: marker.lastModified()
                writeMarker(marker, state, nowMs, screen, startedAtMs)
                true
            }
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
     * it is deleted, and the returned [Finding] says whether a
     * marker CRASH report is owed for it — unless an API-30 exit
     * report already covers the same run (one of
     * [coveringExitTimestamps] within [SUPPRESSION_WINDOW_MS] of
     * the run's start), in which case the marker report is
     * suppressed. No marker at all returns null. The caller files
     * the report (component "SystemExit", [messageFor]); this
     * function only decides and reports what was recorded. Never
     * throws.
     */
    fun inspect(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
    ): Finding? =
        try {
            val marker = file(filesDir)
            if (!marker.exists()) {
                null
            } else {
                val parsed = parse(marker)
                val startedAtMs = parsed.startedAtMs.takeIf { it > 0L } ?: marker.lastModified()
                marker.delete()
                Finding(
                    reportOwed =
                        coveringExitTimestamps.none {
                            abs(it - startedAtMs) <= SUPPRESSION_WINDOW_MS
                        },
                    lastState = parsed.lastState,
                    lastStateAtMs = parsed.lastStateAtMs,
                    lastScreen = parsed.lastScreen,
                    startedAtMs = startedAtMs,
                )
            }
        } catch (_: Exception) {
            null
        }

    /**
     * Boolean form of [inspect] for callers that only need the
     * decision. Never throws.
     */
    fun check(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
    ): Boolean = inspect(filesDir, coveringExitTimestamps)?.reportOwed ?: false

    /**
     * The marker report's message for [finding]: [MARKER_MESSAGE]
     * plus the last recorded state, so triage can tell a
     * foreground death from a background reclaim. Timestamps are
     * ISO-8601 UTC with the raw epoch ms beside them.
     */
    fun messageFor(finding: Finding): String {
        val statePart =
            if (finding.lastStateAtMs > 0L) {
                "last state ${finding.lastState} at ${iso(finding.lastStateAtMs)}" +
                    " (epochMs=${finding.lastStateAtMs})"
            } else {
                "last state ${finding.lastState} (no timestamp recorded)"
            }
        val screenPart = finding.lastScreen?.let { ", screen $it" } ?: ""
        val startedPart =
            if (finding.startedAtMs > 0L) {
                ", run started ${iso(finding.startedAtMs)} (epochMs=${finding.startedAtMs})"
            } else {
                ""
            }
        return "$MARKER_MESSAGE; $statePart$screenPart$startedPart"
    }

    private fun iso(epochMs: Long): String =
        try {
            Instant.ofEpochMilli(epochMs).toString()
        } catch (_: Exception) {
            "epochMs=$epochMs"
        }

    private fun writeMarker(
        marker: File,
        state: String,
        stateAtMs: Long,
        screen: String?,
        startedAtMs: Long,
    ) {
        val body =
            buildString {
                append("state=").append(state).append('\n')
                append("stateAtMs=").append(stateAtMs).append('\n')
                if (screen != null) {
                    append("screen=").append(screen).append('\n')
                }
                append("startedAtMs=").append(startedAtMs).append('\n')
            }
        marker.writeText(body)
        // The mtime stays the run start: the suppression window and
        // any external reader key off it, and a state update must
        // not move it.
        marker.setLastModified(startedAtMs)
    }

    private fun parse(marker: File): Finding {
        var state = STATE_UNKNOWN
        var stateAtMs = 0L
        var screen: String? = null
        var startedAtMs = 0L
        try {
            marker.readLines().forEach { line ->
                val key = line.substringBefore('=', "")
                val value = line.substringAfter('=', "")
                when (key) {
                    "state" -> if (value.isNotEmpty()) state = value
                    "stateAtMs" -> stateAtMs = value.toLongOrNull() ?: 0L
                    "screen" -> screen = value.takeIf { it.isNotEmpty() }
                    "startedAtMs" -> startedAtMs = value.toLongOrNull() ?: 0L
                }
            }
        } catch (_: Exception) {
            // An unreadable or legacy empty marker still counts as
            // a marker; it just records nothing.
        }
        return Finding(false, state, stateAtMs, screen, startedAtMs)
    }
}
