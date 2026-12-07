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
 * a queue failure must never become a second crash. A failed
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

    /** All queued reports, oldest first. Corrupt lines are skipped. */
    fun pending(): List<BugReport> {
        return try {
            val file = queueFile()
            if (!file.exists()) return emptyList()
            file.readLines(Charsets.UTF_8).mapNotNull { BugReportJson.decode(it) }
        } catch (_: Exception) {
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
                file.readLines(Charsets.UTF_8).filter { line ->
                    val decoded = BugReportJson.decode(line)
                    decoded == null || decoded.id !in ids
                }
            writeLines(file, kept)
            true
        } catch (_: Exception) {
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
        }

    private fun enforceCaps() {
        try {
            val file = queueFile()
            if (!file.exists()) return
            var lines = file.readLines(Charsets.UTF_8)
            while ((lines.size > MAX_REPORTS || file.length() > MAX_QUEUE_BYTES) && lines.isNotEmpty()) {
                lines = lines.drop(1)
                writeLines(file, lines)
            }
        } catch (_: Exception) {
            // Caps are best-effort; a failed trim never fails enqueue.
        }
    }

    private fun writeLines(
        file: File,
        lines: List<String>,
    ) {
        file.writeText(if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n", Charsets.UTF_8)
    }
}
