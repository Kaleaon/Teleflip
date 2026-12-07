// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import kotlin.math.abs

/**
 * Previous-run exit inspection (crash-report port P-02, spec §5.4):
 * the pure decision over the previous run's process-exit records.
 * Linkpoint's `inspectPreviousProcessExitReasons` /
 * `ingestHistoricalExitRecords` semantics, ported field-for-field
 * onto TeleFlip's kinds: the Android-coupled side ([AdbReporter])
 * queries `ActivityManager.getHistoricalProcessExitReasons` on
 * API 30+ and hands the records here; this decides which ones
 * become CRASH reports. Pure JVM, no Android classes, so the
 * off-Gradle pure suite covers it.
 *
 * A record becomes a report when its reason is one of the four
 * interesting ones (JVM crash, native crash, ANR, low-memory
 * kill), it is newer than the watermark (the last exit timestamp
 * already inspected, kept in `teleflip_prefs`), and — for a JVM
 * crash only — no CRASH report is already queued within 15 s of
 * it (the uncaught handler would have captured that crash
 * already; the exit record would double-file it). Native, ANR,
 * and low-memory records are never JVM-captured, so the 15 s
 * skip never applies to them.
 *
 * The message is the spec §3 label for the reason; the stack
 * trace's first line is `"<label> in <processName>"` with the
 * platform description appended when present — so each reason
 * fingerprints distinctly ([CrashFingerprint] seeds on the trace's
 * first line and top frames) and the report's detail still reads
 * as a plain sentence. A marker report (no trace at all) keeps
 * the title-only fingerprint and never collides with these.
 */
object ProcessExitInspector {
    /**
     * A queued JVM crash within this window of an exit record
     * counts as the same crash — skip the exit report (spec §5.4).
     */
    const val JVM_CRASH_DEDUP_WINDOW_MS: Long = 15_000L

    /** The platform exit reasons this port cares about, in [ApplicationExitInfo] terms. */
    enum class ExitReason {
        CRASH,
        CRASH_NATIVE,
        ANR,
        LOW_MEMORY,
        OTHER,
    }

    /** One platform exit record, stripped of Android types. */
    data class HistoricalExitRecord(
        val timestampMs: Long,
        val reason: ExitReason,
        val status: Int,
        val processName: String,
        val description: String?,
    )

    /** One exit report to file: the record's timestamp, message, and trace. */
    data class ExitReport(
        val timestampMs: Long,
        val message: String,
        val stackTrace: String?,
    )

    /**
     * Which of [records] become reports. [lastWatermarkMs] is the
     * newest exit timestamp already inspected; [recentJvmCrashEpochs]
     * are the queued CRASH reports' timestamps (the 15 s dup-skip
     * input). Never throws; an empty list files nothing.
     */
    fun decide(
        records: List<HistoricalExitRecord>,
        lastWatermarkMs: Long,
        recentJvmCrashEpochs: List<Long>,
    ): List<ExitReport> {
        return records
            .filter { it.reason != ExitReason.OTHER && it.timestampMs > lastWatermarkMs }
            .filterNot { record ->
                record.reason == ExitReason.CRASH &&
                    recentJvmCrashEpochs.any { epoch ->
                        abs(epoch - record.timestampMs) <= JVM_CRASH_DEDUP_WINDOW_MS
                    }
            }.map { record ->
                val label = labelFor(record)
                ExitReport(
                    timestampMs = record.timestampMs,
                    message = label,
                    stackTrace = stackTraceFor(record, label),
                )
            }
    }

    /** The spec §3 label for a record's reason. */
    private fun labelFor(record: HistoricalExitRecord): String =
        when (record.reason) {
            ExitReason.CRASH -> "Crash"
            ExitReason.CRASH_NATIVE -> "Native Crash (SIG${record.status})"
            ExitReason.ANR -> "Application Not Responding (ANR)"
            ExitReason.LOW_MEMORY -> "Low Memory Kill (LMK)"
            // Unreachable: decide filters OTHER out before mapping.
            ExitReason.OTHER -> "Exit"
        }

    /** `"<label> in <processName>"`, the platform description appended when present. */
    private fun stackTraceFor(
        record: HistoricalExitRecord,
        label: String,
    ): String {
        val head = "$label in ${record.processName}"
        val description = record.description?.trim()?.ifEmpty { null }
        return if (description != null) "$head\n$description" else head
    }
}
