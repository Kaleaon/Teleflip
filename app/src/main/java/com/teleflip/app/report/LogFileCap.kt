// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

/**
 * Size bound for teleflip_reports.log (standards gap SEC-08).
 *
 * The report log is the on-device record for automatic bug reporting
 * (queue item 6): crash and error lines land here, and the
 * structured reports queued from them flush automatically to the
 * bug-report endpoint ([AdbReporter.flushQueuedReports]) with a
 * redacted tail of this log attached. (The planned Vercel ingest
 * endpoint was removed entirely by Joe's order, Dec 4, 2026.)
 * Without a cap the file grows forever on a storage-tight Go phone, so [AdbReporter] trims it back to
 * [MAX_LOG_FILE_BYTES] every time the log file is (re)attached —
 * which happens once per app start.
 */
object LogFileCap {
    /** Maximum retained size of teleflip_reports.log. */
    const val MAX_LOG_FILE_BYTES: Int = 200 * 1024

    /** True when a log file of [fileLength] bytes needs trimming. */
    fun needsTrim(fileLength: Long): Boolean = fileLength > MAX_LOG_FILE_BYTES

    /**
     * Returns the bytes to keep from [bytes]: the whole input when it
     * fits inside [maxBytes], otherwise the last [maxBytes] bytes
     * starting at the first line boundary at or after the cut, so no
     * partial first line is kept. Starting after a newline is also
     * UTF-8 safe: a newline byte can never appear inside a multi-byte
     * character. When the tail holds no newline at all (one huge
     * line), the last [maxBytes] bytes are kept as-is.
     */
    fun trimTail(
        bytes: ByteArray,
        maxBytes: Int = MAX_LOG_FILE_BYTES,
    ): ByteArray {
        if (bytes.size <= maxBytes) {
            return bytes
        }
        val cut = bytes.size - maxBytes
        var start = cut
        while (start < bytes.size && bytes[start] != '\n'.code.toByte()) {
            start++
        }
        return if (start < bytes.size) {
            bytes.copyOfRange(start + 1, bytes.size)
        } else {
            bytes.copyOfRange(cut, bytes.size)
        }
    }
}
