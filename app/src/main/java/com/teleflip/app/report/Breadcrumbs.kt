// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Breadcrumb ring (crash-report port P-04, spec §5.3): the
 * structured "what just happened" trail attached to crash reports
 * — connect started, auth state changed, update check ran, flush
 * attempted — so a report says what led up to it, not just where
 * it died. Linkpoint's shape: max 60 entries, each sanitized via
 * [ReportRedactor] and capped at 240 chars, `"<category>:
 * <message>"`, timestamped at record time. Pure JVM, no Android
 * classes, so the off-Gradle pure suite covers it. All methods
 * are synchronized: [AdbReporter] records from the main thread,
 * worker threads, and the dying thread on the crash path.
 */
class Breadcrumbs(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        /** Maximum entries kept; the 61st evicts the oldest. */
        const val MAX_BREADCRUMBS: Int = 60

        /** Maximum chars per entry, timestamp included. */
        const val MAX_ENTRY_CHARS: Int = 240
    }

    private val entries = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /**
     * Records one breadcrumb. Never throws: a breadcrumb failure
     * must never break the caller (in particular never the crash
     * path). Entries are redacted at record time, so a secret
     * passed here can never reach the queue.
     */
    @Synchronized
    fun record(
        category: String,
        message: String,
    ) {
        try {
            val time = timeFormat.format(Date(clock()))
            val entry = ReportRedactor.redact("[$time] $category: $message").take(MAX_ENTRY_CHARS)
            entries.addLast(entry)
            while (entries.size > MAX_BREADCRUMBS) {
                entries.removeFirst()
            }
        } catch (_: Exception) {
            // Breadcrumbs are best-effort diagnostics; drop the
            // entry rather than throwing into the caller.
        }
    }

    /** A copy of the ring, oldest first. */
    @Synchronized
    fun snapshot(): List<String> = entries.toList()

    /** Current entry count, for tests. */
    @Synchronized
    fun size(): Int = entries.size

    /** Empties the ring — test isolation ([AdbReporter.resetForTest]). */
    @Synchronized
    fun clear() {
        entries.clear()
    }
}
