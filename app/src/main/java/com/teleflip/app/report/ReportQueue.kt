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
 * a phone number, or a login code. Reports stay queued until the
 * ingest endpoint is live; [pending] hands them to the flush step,
 * which calls [remove] with the ids that got a 2xx — failures stay
 * queued for the next flush. The queue is capped at [MAX_REPORTS]
 * reports and [MAX_QUEUE_BYTES] bytes; the oldest reports are
 * dropped first, so a crash loop can never fill the phone.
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
     * caps. Returns false when the report could not be queued.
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
                )
            queueFile().appendText(BugReportJson.encode(redacted) + "\n", Charsets.UTF_8)
            enforceCaps()
            true
        } catch (_: Exception) {
            false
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
     * Drops the reports whose ids are in [ids] — the ones the flush
     * step delivered. Lines that fail to decode are kept: they are
     * corrupt, not delivered, and the caps trim them eventually.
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
