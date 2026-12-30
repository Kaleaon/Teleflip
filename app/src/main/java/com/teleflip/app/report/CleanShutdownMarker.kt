// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.io.File
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
 * state never changes whether a report is owed, but since
 * Dec 29, 2026 it sets the report's kind ([reportKindFor]):
 * background / activity-destroyed endings are the expected
 * Android Go reclaim / normal-exit shape and file as ERROR, so
 * CRASH keeps meaning a foreground or startup death. Legacy
 * empty markers (pre-state builds) read as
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
@Suppress("TooManyFunctions")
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

    internal const val IO_THREAD_NAME: String = "CleanShutdownMarker-IO"
    private const val IO_IDLE_TIMEOUT_SECONDS: Long = 30L

    /** Guards all on-disk marker reads, writes, and deletes plus [lastWrittenState]. */
    private val markerLock = Any()

    /**
     * Lightweight lock for in-memory deduplication and startup buffering.
     * Never held during disk I/O and never acquires [markerLock] (lock
     * order is strictly [markerLock] -> [queueLock]), so callers on the
     * Android main thread never block behind flash storage I/O.
     */
    private val queueLock = Any()

    private var lastWrittenState: MarkerStateKey? = null
    private var lastQueuedState: MarkerStateKey? = null
    private val pendingStartupTokens = LinkedHashSet<Any>()
    private val deferredOps = ArrayList<PendingMarkerOp>()

    private val ioExecutorStarted = AtomicBoolean(false)

    /**
     * Dedicated single-threaded daemon executor for marker I/O,
     * isolated from `AdbReporter-Worker` HTTP flushes. Core thread
     * timeout is enabled so the worker reclaims its native thread
     * stack when idle on 48 MiB heap API 27 Android Go devices.
     */
    private val ioExecutor: ThreadPoolExecutor by lazy {
        ioExecutorStarted.set(true)
        ThreadPoolExecutor(
            1,
            1,
            IO_IDLE_TIMEOUT_SECONDS,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
        ) { runnable ->
            Thread(runnable, IO_THREAD_NAME).apply { isDaemon = true }
        }.apply {
            allowCoreThreadTimeOut(true)
        }
    }

    /** What a found marker recorded about the previous run. */
    data class Finding(
        /** True when a marker report is owed (kind per [reportKindFor]). */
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
        synchronized(markerLock) {
            writeLocked(filesDir, nowMs)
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
        synchronized(markerLock) {
            val wrote = recordStateLocked(filesDir, state, screen, nowMs)
            val key = if (wrote) MarkerStateKey(filesDir.absolutePath, state, screen) else null
            lastWrittenState = key
            syncQueuedStateIfIdle(key)
            wrote
        }

    /**
     * Dispatches [recordState] onto [IO_THREAD_NAME] without blocking
     * the calling thread. Captures [nowMs] on the calling thread and
     * deduplicates consecutive identical `(state, screen)` transitions
     * in memory before writing. Never throws.
     */
    fun recordStateAsync(
        filesDir: File,
        state: String,
        screen: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val key = MarkerStateKey(filesDir.absolutePath, state, screen)
        val op = PendingMarkerOp.RecordState(filesDir, state, screen, nowMs)
        synchronized(queueLock) {
            if (lastQueuedState != key) {
                lastQueuedState = key
                if (pendingStartupTokens.isNotEmpty()) {
                    deferredOps.add(op)
                } else {
                    postToIoExecutor { executePendingOp(op) }
                }
            }
        }
    }

    /**
     * Removes the marker: the clean-exit path. Returns true when
     * no marker remains. Never throws.
     */
    fun remove(filesDir: File): Boolean =
        synchronized(markerLock) {
            val removed =
                try {
                    val marker = file(filesDir)
                    !marker.exists() || marker.delete()
                } catch (_: Exception) {
                    false
                }
            lastWrittenState = null
            syncQueuedStateIfIdle(null)
            removed
        }

    /**
     * Dispatches [remove] onto [IO_THREAD_NAME] without blocking
     * the calling thread or waiting behind `AdbReporter-Worker`
     * HTTP flushes. Never throws.
     */
    fun removeAsync(filesDir: File) {
        val op = PendingMarkerOp.Remove(filesDir)
        synchronized(queueLock) {
            lastQueuedState = null
            if (pendingStartupTokens.isNotEmpty()) {
                deferredOps.add(op)
            } else {
                postToIoExecutor { executePendingOp(op) }
            }
        }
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
        synchronized(markerLock) {
            inspectLocked(filesDir, coveringExitTimestamps)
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
     * The report kind for [finding] (Dec 29, 2026): a run last
     * seen in the background or with its activity destroyed ended
     * the way Android Go reclaim and normal exits end — dozens of
     * identical CRASH reports on Joe's Schok proved that shape is
     * noise, not a foreground death — so it files as
     * [ReportKind.ERROR], still recorded and fingerprinted, just
     * not a crash. Foreground, started (a startup death must stay
     * loud), and unknown (legacy markers carry no state) stay
     * [ReportKind.CRASH].
     */
    fun reportKindFor(finding: Finding): ReportKind =
        when (finding.lastState) {
            STATE_BACKGROUND, STATE_ACTIVITY_DESTROYED -> ReportKind.ERROR
            else -> ReportKind.CRASH
        }

    /**
     * Registers a cold-startup inspection gate synchronously before
     * `AdbReporter.inspectPreviousRun` returns, so any lifecycle
     * [recordStateAsync] or [removeAsync] calls that arrive before
     * startup [inspect] + [write] finishes are buffered and applied
     * immediately afterward in FIFO order.
     */
    internal fun beginStartupInspection(): Any {
        val token = Any()
        synchronized(queueLock) {
            pendingStartupTokens.add(token)
        }
        return token
    }

    /**
     * Executes the cold-startup [inspect] + [write] pair atomically
     * on [IO_THREAD_NAME] under [markerLock], then releases [token]
     * and drains any buffered lifecycle updates onto [IO_THREAD_NAME].
     * Returns the previous run's [Finding] to `AdbReporter-Worker`.
     * Never throws.
     */
    internal fun completeStartupInspection(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
        token: Any,
        nowMs: Long = System.currentTimeMillis(),
    ): Finding? {
        var result: Finding? = null
        val latch = CountDownLatch(1)
        val posted =
            postToIoExecutor {
                try {
                    result = inspectAndWriteLocked(filesDir, coveringExitTimestamps, nowMs)
                } finally {
                    releaseStartupTokenAndDrain(token)
                    latch.countDown()
                }
            }
        if (posted) {
            try {
                latch.await()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        } else {
            try {
                result = inspectAndWriteLocked(filesDir, coveringExitTimestamps, nowMs)
            } finally {
                releaseStartupTokenAndDrain(token)
            }
        }
        return result
    }

    /**
     * Releases [token] if [completeStartupInspection] did not run
     * (for example, test reset disabled inspection or an early error
     * occurred), draining any buffered lifecycle updates so they are
     * never stranded.
     */
    internal fun cancelStartupInspectionIfPending(token: Any) {
        releaseStartupTokenAndDrain(token)
    }

    /**
     * Barrier for unit tests asserting on async marker work posted
     * to [IO_THREAD_NAME]. No-op if already on [IO_THREAD_NAME] or
     * if no async work has ever been scheduled.
     */
    internal fun awaitIoForTest(timeoutMs: Long = 5_000L) {
        if (!ioExecutorStarted.get() || Thread.currentThread().name == IO_THREAD_NAME) return
        val latch = CountDownLatch(1)
        if (postToIoExecutor { latch.countDown() }) {
            try {
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /**
     * Clears in-memory deduplication and startup-gate state and
     * drains any in-flight marker I/O for test isolation.
     */
    internal fun resetForTest() {
        synchronized(queueLock) {
            pendingStartupTokens.clear()
            deferredOps.clear()
            lastQueuedState = null
        }
        awaitIoForTest()
        synchronized(markerLock) {
            lastWrittenState = null
            synchronized(queueLock) {
                lastQueuedState = null
            }
        }
    }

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

    private fun inspectAndWriteLocked(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
        nowMs: Long,
    ): Finding? =
        synchronized(markerLock) {
            val finding = inspectLocked(filesDir, coveringExitTimestamps)
            writeLocked(filesDir, nowMs)
            finding
        }

    private fun writeLocked(
        filesDir: File,
        nowMs: Long,
    ): Boolean =
        try {
            writeMarker(file(filesDir), STATE_STARTED, nowMs, null, nowMs)
            val key = MarkerStateKey(filesDir.absolutePath, STATE_STARTED, null)
            lastWrittenState = key
            syncQueuedStateIfIdle(key)
            true
        } catch (_: Exception) {
            false
        }

    private fun recordStateLocked(
        filesDir: File,
        state: String,
        screen: String?,
        nowMs: Long,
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

    private fun inspectLocked(
        filesDir: File,
        coveringExitTimestamps: List<Long>,
    ): Finding? =
        try {
            val marker = file(filesDir)
            if (!marker.exists()) {
                lastWrittenState = null
                syncQueuedStateIfIdle(null)
                null
            } else {
                val parsed = parse(marker)
                val startedAtMs = parsed.startedAtMs.takeIf { it > 0L } ?: marker.lastModified()
                marker.delete()
                lastWrittenState = null
                syncQueuedStateIfIdle(null)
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

    private fun syncQueuedStateIfIdle(key: MarkerStateKey?) {
        synchronized(queueLock) {
            if (pendingStartupTokens.isEmpty() && deferredOps.isEmpty()) {
                lastQueuedState = key
            }
        }
    }

    private fun releaseStartupTokenAndDrain(token: Any) {
        synchronized(queueLock) {
            if (!pendingStartupTokens.remove(token)) return
            if (pendingStartupTokens.isEmpty() && deferredOps.isNotEmpty()) {
                val toRun = deferredOps.toList()
                deferredOps.clear()
                postToIoExecutor {
                    for (op in toRun) {
                        executePendingOp(op)
                    }
                }
            }
        }
    }

    private fun executePendingOp(op: PendingMarkerOp) {
        when (op) {
            is PendingMarkerOp.RecordState -> {
                synchronized(markerLock) {
                    val key = MarkerStateKey(op.filesDir.absolutePath, op.state, op.screen)
                    if (lastWrittenState != key) {
                        val wrote = recordStateLocked(op.filesDir, op.state, op.screen, op.nowMs)
                        lastWrittenState = if (wrote) key else null
                    }
                }
            }
            is PendingMarkerOp.Remove -> remove(op.filesDir)
        }
    }

    private fun postToIoExecutor(task: () -> Unit): Boolean =
        try {
            ioExecutor.execute(task)
            true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
}

private data class MarkerStateKey(
    val filesDirPath: String,
    val state: String,
    val screen: String?,
)

private sealed interface PendingMarkerOp {
    data class RecordState(
        val filesDir: File,
        val state: String,
        val screen: String?,
        val nowMs: Long,
    ) : PendingMarkerOp

    data class Remove(
        val filesDir: File,
    ) : PendingMarkerOp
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
    val tempFile = File(marker.parentFile, "${CleanShutdownMarker.MARKER_FILE_NAME}.tmp")
    try {
        tempFile.writeText(body)
        // The mtime stays the run start: the suppression window and
        // any external reader key off it, and a state update must
        // not move it.
        tempFile.setLastModified(startedAtMs)
        if (!tempFile.renameTo(marker)) {
            if (marker.exists()) {
                marker.delete()
            }
            if (!tempFile.renameTo(marker)) {
                tempFile.delete()
                marker.writeText(body)
                marker.setLastModified(startedAtMs)
            }
        }
    } catch (e: Exception) {
        if (tempFile.exists()) {
            tempFile.delete()
        }
        throw e
    }
}

private fun parse(marker: File): CleanShutdownMarker.Finding {
    var state = CleanShutdownMarker.STATE_UNKNOWN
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
    return CleanShutdownMarker.Finding(false, state, stateAtMs, screen, startedAtMs)
}
