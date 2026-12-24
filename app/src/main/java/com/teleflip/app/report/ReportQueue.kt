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
 * in place instead of appending a duplicate line, so a crash
 * loop costs one queue slot per distinct crash. The first
 * occurrence's id and timestamp never move: the endpoint dedups
 * a resend by epochMs+id, so rewriting the timestamp on a bump
 * would turn an at-least-once resend (send stored server-side
 * but the ack or the queue drop lost — Dec 24, 2026, same
 * capture filed at occurrenceCount 1 then 2, 17 s apart) into
 * a second filing instead of a duplicate-200.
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
    private val queueLock = Any()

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
     * Redacts and appends [report] to the queue in a single synchronized
     * pass while enforcing [MAX_REPORTS] and [MAX_QUEUE_BYTES] — unless
     * a report with the same non-empty fingerprint is already queued
     * (crash-report port P-03, spec §5.5), in which case that line's
     * occurrence count is bumped in place (id and timestamp stay at
     * the first occurrence — see the class KDoc) and nothing is
     * appended. Returns false when the report could not be queued.
     */
    fun enqueue(report: BugReport): Boolean =
        try {
            val redacted = redactReport(report)
            synchronized(queueLock) {
                if (!queueDir.exists()) {
                    queueDir.mkdirs()
                }
                enqueueLocked(redacted)
            }
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }

    private fun redactReport(report: BugReport): BugReport =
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

    private class ScannedQueue(
        val lines: MutableList<String>,
        var totalBytes: Long,
        val matchedDuplicate: Boolean,
    )

    private fun enqueueLocked(redacted: BugReport): Boolean {
        val file = queueFile()
        if (!file.exists()) {
            writeInitialReport(file, redacted)
            return true
        }

        val scanned = scanAndBumpDuplicate(file, redacted)
        if (!scanned.matchedDuplicate) {
            val encodedNew = BugReportJson.encode(redacted)
            val newLineBytes = encodedNew.toByteArray(Charsets.UTF_8).size + 1L
            if (scanned.lines.size + 1 <= MAX_REPORTS && scanned.totalBytes + newLineBytes <= MAX_QUEUE_BYTES) {
                file.appendText(encodedNew + "\n", Charsets.UTF_8)
                return true
            }
            scanned.lines.add(encodedNew)
            scanned.totalBytes += newLineBytes
        }

        writeLines(file, trimToCaps(scanned.lines, scanned.totalBytes))
        return true
    }

    private fun writeInitialReport(
        file: File,
        redacted: BugReport,
    ) {
        val encodedNew = BugReportJson.encode(redacted)
        val newBytes = encodedNew.toByteArray(Charsets.UTF_8).size + 1L
        if (newBytes <= MAX_QUEUE_BYTES) {
            file.appendText(encodedNew + "\n", Charsets.UTF_8)
        } else {
            writeLines(file, emptyList())
        }
    }

    private fun scanAndBumpDuplicate(
        file: File,
        redacted: BugReport,
    ): ScannedQueue {
        val lines = mutableListOf<String>()
        var totalBytes = 0L
        var matchedDuplicate = false
        val fingerprint = redacted.fingerprint
        file.bufferedReader(Charsets.UTF_8).useLines { seq ->
            for (line in seq) {
                val bumped = if (!matchedDuplicate) bumpLineIfMatch(line, fingerprint) else null
                if (bumped != null) {
                    matchedDuplicate = true
                }
                val keptLine = bumped ?: line
                lines.add(keptLine)
                totalBytes += keptLine.toByteArray(Charsets.UTF_8).size + 1L
            }
        }
        return ScannedQueue(lines, totalBytes, matchedDuplicate)
    }

    private fun bumpLineIfMatch(
        line: String,
        fingerprint: String,
    ): String? {
        if (fingerprint.isEmpty()) return null
        val decoded = BugReportJson.decode(line) ?: return null
        if (decoded.fingerprint != fingerprint) return null
        // Count only: id + epochMs are the endpoint's dedup key,
        // so they stay at the first occurrence (class KDoc).
        return BugReportJson.encode(
            decoded.copy(occurrenceCount = decoded.occurrenceCount + 1),
        )
    }

    private fun trimToCaps(
        lines: List<String>,
        initialBytes: Long,
    ): List<String> {
        var bytes = initialBytes
        var drop = 0
        while (
            drop < lines.size &&
            (lines.size - drop > MAX_REPORTS || bytes > MAX_QUEUE_BYTES)
        ) {
            bytes -= lines[drop].toByteArray(Charsets.UTF_8).size + 1L
            drop++
        }
        return if (drop > 0) lines.subList(drop, lines.size) else lines
    }

    /**
     * All queued reports, oldest first, at most [MAX_REPORTS] —
     * the cap [enqueue] maintains, re-applied here so a queue
     * file that somehow grew past it cannot make the reporter
     * allocate without bound. Corrupt lines are skipped. The
     * file is streamed line by line: only one raw line is alive
     * next to the decoded reports, never the whole file at once.
     */
    fun pending(): List<BugReport> {
        return try {
            synchronized(queueLock) {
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
            }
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
            synchronized(queueLock) {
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
            }
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    /** Drops every queued report. Returns false only on an I/O error. */
    fun clear(): Boolean =
        try {
            synchronized(queueLock) {
                val file = queueFile()
                if (file.exists()) file.delete()
                true
            }
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }

    private fun writeLines(
        file: File,
        lines: List<String>,
    ) {
        val content = if (lines.isEmpty()) "" else lines.joinToString("\n") + "\n"
        val parent = file.parentFile
        val tmpFile = if (parent != null) File(parent, "${file.name}.tmp") else File("${file.path}.tmp")
        var replaced = false
        try {
            tmpFile.writeText(content, Charsets.UTF_8)
            replaced = tmpFile.renameTo(file)
            if (!replaced && file.delete()) {
                replaced = tmpFile.renameTo(file)
            }
            if (!replaced) {
                file.writeText(content, Charsets.UTF_8)
            }
        } finally {
            if (!replaced && tmpFile.exists()) {
                tmpFile.delete()
            }
        }
    }
}
