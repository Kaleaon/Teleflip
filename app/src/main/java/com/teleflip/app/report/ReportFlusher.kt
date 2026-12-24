// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

/**
 * The §5 flush walk for queued bug reports (queue item 6:
 * automatic bug reporting; Joe's order Dec 6, 2026).
 *
 * Pure Kotlin, no Android imports, so this runs in plain JUnit
 * like [ReportHttpSender] — the [send] seam is injected, so tests
 * fake every outcome without a network. [AdbReporter] wires it to
 * the real queue ([AdbReporter.pendingReports] /
 * [AdbReporter.dropReport]) and the real key
 * (`BuildConfig.BUG_REPORT_KEY`) on a background thread; the
 * triggers that call it land in step 3.
 *
 * The walk is oldest-first and stops at the first report that
 * stays queued (401 / 422 / 5xx / network), so one bad report
 * never burns the rest of the queue; a dropped report advances
 * to the next. A sent report whose queue drop fails also stops
 * the walk (logged): it stays queued and the next flush resends
 * it, which the endpoint dedups by epochMs+id — but walking on
 * past it would send newer reports while a sent one still sits
 * at the head, and silently ignoring the failed drop hid the
 * Dec 24, 2026 duplicate filing's other half. A blank key or endpoint is a silent no-op — the
 * sender returns [SendResult.KeepQueued] without opening a
 * connection, so the walk stops on the first report and nothing
 * is sent or dropped (the rollback valve, WIRING §9).
 */
object ReportFlusher {
    /**
     * Flushes the reports [pending] returns, oldest first.
     * [drop] confirms a sent report out of the queue; [log] takes
     * the local-log lines for the two outcomes the caller must
     * record — a 422 rejection and an oversized drop. Never
     * throws: a failing [pending] reads as an empty queue, and a
     * throwing [send] keeps the report queued.
     */
    fun flush(
        pending: () -> List<BugReport>,
        drop: (String) -> Boolean,
        appKey: String,
        endpoint: String = ReportHttpSender.DEFAULT_ENDPOINT,
        send: (BugReport, String, String) -> SendResult = { report, key, ep -> ReportHttpSender.send(report, key, ep) },
        log: (String) -> Unit = {},
    ) {
        val reports =
            try {
                pending()
            } catch (_: Exception) {
                emptyList()
            } catch (_: OutOfMemoryError) {
                // Reporting must never be what kills the app
                // (Dec 12, 2026: the reporter OOM'd on a
                // heap-saturated phone and took the process).
                emptyList()
            }
        for (report in reports) {
            val result =
                try {
                    send(report, appKey, endpoint)
                } catch (_: Exception) {
                    SendResult.KeepQueued
                } catch (_: OutOfMemoryError) {
                    return
                }
            val advance =
                when (result) {
                    SendResult.Sent ->
                        dropOrLog(report, drop, log, "sent but queue drop failed: kept queued, resend dedups server-side")
                    SendResult.DropTooLarge ->
                        dropOrLog(report, drop, log, "could not be dropped from the queue").also { dropped ->
                            if (dropped) log("Dropped oversized report ${report.id} after a 413 retry")
                        }
                    SendResult.KeepQueuedRejected -> {
                        log("Report ${report.id} rejected (422): kept queued for a redactor fix")
                        false
                    }
                    SendResult.KeepQueued -> false
                }
            if (!advance) break
        }
    }

    /** Drops [report] after a terminal send outcome; false (walk stops) when the drop fails. */
    private fun dropOrLog(
        report: BugReport,
        drop: (String) -> Boolean,
        log: (String) -> Unit,
        failureSuffix: String,
    ): Boolean {
        if (drop(report.id)) return true
        log("Report ${report.id} $failureSuffix")
        return false
    }
}
