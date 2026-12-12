// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.io.File

/**
 * Persistent on-device queue for structured bug reports (queue item
 * 6: automatic bug reporting).
 *
 * One append-only JSON-lines file, `bug_reports_queue.jsonl`, in the
 * given directory (the wiring run points it at the app's files dir).
 * One file — not one file per report, as the Linkpoint spec does —
 * because this phone is a storage-tight Go device and a single
 * capped file is cheaper to bound, to trim, and to flush.
 *
 * [enqueue] redacts every text field through [ReportRedactor]
 * first, so nothing queued can carry a credential, a session key,
 * a phone number, or a login code. Queued reports flush
 * automatically to the hands-off endpoint in
 * ~/workspace/bug-report-endpoint/ ([AdbReporter.flushQueuedReports],
 * [ReportHttpSender]) — at launch, right after capture, and when
 * connectivity returns; a report that cannot send stays queued for
 * the next flush. The manual fallback is the user's mail composer:
 * [pendingMailtoUris] builds a `mailto:` URI per queued report
 * ([BugReportEmail]) and [remove] drops the ids once the mail was
 * sent. (The planned Vercel ingest endpoint was removed entirely
 * by Joe's order, Dec 4, 2026.) [pending] lists what is queued. The
 * queue is capped at [MAX_REPORTS]
 * reports and [MAX_QUEUE_BYTES] bytes; the oldest reports are
 * dropped first, so a crash loop can never fill the phone. A
 * repeat of a crash already queued (same non-empty fingerprint,
 * crash-report port P-03) bumps that report's occurrence count
 * and timestamp in place instead of appending a duplicate line,
 * so a crash loop costs one queue slot per distinct crash.
 *
 * Every method never throws: this code runs on the crash path, and
 * a queue failure must never become a second crash — including
 * [OutOfMemoryError], which is an [Error], not an [Exception]:
 * on Dec 12, 2026 the reporter itself OOM'd in [pending] on a
 * heap-saturated phone and the uncaught error killed the app.
 * Every entry point therefore catches OOM explicitly and fails
 * soft (false / empty), and [pending] streams the file line by
 * line instead of materialising every raw line next to every
 * decoded report. A failed
 * [enqueue] returns false and the report is lost — the log file
 * (`teleflip_reports.log`) still holds the same crash line.
 */
class ReportQueue(
    private val queueDir: File,
) {
    companion object {
        /** Queue file name inside [queueDir]. */
        const val QUEUE_FILE_NAME: String = "bug_reports_queue.jsonl"

        /** Maximum reports retained; older ones are dropped first. */
        const val MAX_REPORTS: Int = 20

        /** Maximum queue file size; older reports are dropped first. */
        const val MAX_QUEUE_BYTES: Long = 256 * 1024
    }

    private fun queueFile(): File = File(queueDir, QUEUE_FILE_NAME)

    /**
     * Redacts and appends [report] to the queue, then enforces the
     * caps — unless a report with the same non-empty fingerprint
     * is already queued (crash-report port P-03, spec §5.5), in
     * which case that line's occurrence count and timestamp are
     * bumped in place and nothing is appended. Returns false when
     * the report could not be queued.
     */
    fun enqueue(report: BugReport): Boolean =
        try {
            if (!queueDir.exists()) {
                queueDir.mkdirs()
            }
            val redacted =
                report.copy(
                    message = ReportRedactor.redact(report.message),
                    stackTrace = report.stackTrace?.let { ReportRedactor.redact(it) },
                    logTail = report.logTail.map { ReportRedactor.redact(it) },
                    // Crash-report port (P-04): breadcrumbs are
                    // already sanitized at record time; the queue
                    // is the last gate before disk, so they are
                    // redacted here too, like every other field.
                    breadcrumbs = report.breadcrumbs.map { ReportRedactor.redact(it) },
                )
            if (redacted.fingerprint.isNotEmpty() && bumpDuplicate(redacted)) {
                enforceCaps()
                true
            } else {
                queueFile().appendText(BugReportJson.encode(redacted) + "\n", Charsets.UTF_8)
                enforceCaps()
                true
            }
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }

    /**
     * Bumps the queued report with the same fingerprint as
     * [report]: its [BugReport.occurrenceCount] goes up by one
     * and its [BugReport.epochMs] moves to the new occurrence's
     * time, rewritten in place at the same line position — the
     * first occurrence's id, message, and stack trace are kept.
     * Returns true when a line was bumped, false when no queued
     * report carries that fingerprint (or the file is absent).
     * An empty fingerprint never matches: queue lines written
     * before the port carry none and must not collapse together.
     */
    private fun bumpDuplicate(report: BugReport): Boolean {
        val file = queueFile()
        if (!file.exists()) return false
        val lines = file.readLines(Charsets.UTF_8).toMutableList()
        for (index in lines.indices) {
            val decoded = BugReportJson.decode(lines[index]) ?: continue
            if (decoded.fingerprint != report.fingerprint) continue
            lines[index] =
                BugReportJson.encode(
                    decoded.copy(
                        occurrenceCount = decoded.occurrenceCount + 1,
                        epochMs = report.epochMs,
                    ),
                )
            writeLines(file, lines)
            return true
        }
        return false
    }

    /**
     * All queued reports, oldest first, at most [MAX_REPORTS] —
     * the cap [enforceCaps] maintains, re-applied here so a queue
     * file that somehow grew past it cannot make the reporter
     * allocate without bound. Corrupt lines are skipped. The
     * file is streamed line by line: only one raw line is alive
     * next to the decoded reports, never the whole file at once.
     */
    fun pending(): List<BugReport> {
        return try {
            val file = queueFile()
            if (!file.exists()) return emptyList()
            val reports = mutableListOf<BugReport>()
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (reports.size >= MAX_REPORTS) break
                    BugReportJson.decode(line)?.let { reports.add(it) }
                }
            }
            reports
        } catch (_: Exception) {
            emptyList()
        } catch (_: OutOfMemoryError) {
            emptyList()
        }
    }

    /**
     * `mailto:` URIs for every queued report, oldest first — the
     * send step ([BugReportEmail.mailtoUri]). The caller opens each
     * URI in the mail composer and drops the sent ids with [remove].
     */
    fun pendingMailtoUris(): List<String> =
        try {
            pending().map { BugReportEmail.mailtoUri(it) }
        } catch (_: Exception) {
            emptyList()
        } catch (_: OutOfMemoryError) {
            emptyList()
        }

    /**
     * Drops the reports whose ids are in [ids] — the ones handled
     * locally. Lines that fail to decode are kept: they are
     * corrupt, not handled, and the caps trim them eventually.
     */
    fun remove(ids: Set<String>): Boolean {
        return try {
            val file = queueFile()
            if (!file.exists()) return true
            val kept =
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines
                        .filter { line ->
                            val decoded = BugReportJson.decode(line)
                            decoded == null || decoded.id !in ids
                        }.toList()
                }
            writeLines(file, kept)
            true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    /** Drops every queued report. Returns false only on an I/O error. */
    fun clear(): Boolean =
        try {
            val file = queueFile()
            if (file.exists()) file.delete()
            true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }

    private fun enforceCaps() {
        try {
            val file = queueFile()
            if (!file.exists()) return
            // One pass, one rewrite: the old loop dropped one
            // line and rewrote the whole file per excess report,
            // multiplying allocation and I/O on the crash path
            // exactly when the heap is saturated.
            val lines = file.readLines(Charsets.UTF_8)
            var bytes = file.length()
            var drop = 0
            while (
                drop < lines.size &&
                (lines.size - drop > MAX_REPORTS || bytes > MAX_QUEUE_BYTES)
            ) {
                bytes -= lines[drop].toByteArray(Charsets.UTF_8).size + 1L
                drop++
            }
            if (drop > 0) writeLines(file, lines.drop(drop))
        } catch (_: Exception) {
            // Caps are best-effort; a failed trim never fails enqueue.
        } catch (_: OutOfMemoryError) {
            // Same: never let cap enforcement kill the app.
        }
    }

    private fun writeLines(
        file: File,
        lines: List<String>,
    ) {
        file.writeText(if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n", Charsets.UTF_8)
    }
}
