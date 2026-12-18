// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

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
 * [MAX_LOG_FILE_BYTES] on startup and whenever runtime writes cross
 * [RUNTIME_TRIM_THRESHOLD_BYTES].
 */
object LogFileCap {
    /** Maximum retained size of teleflip_reports.log. */
    const val MAX_LOG_FILE_BYTES: Int = 200 * 1024

    /** Runtime hysteresis threshold: trim back to [MAX_LOG_FILE_BYTES] once exceeded. */
    const val RUNTIME_TRIM_THRESHOLD_BYTES: Int = 256 * 1024

    /** True when a log file of [fileLength] bytes needs startup trimming. */
    fun needsTrim(fileLength: Long): Boolean = fileLength > MAX_LOG_FILE_BYTES

    /** True when a log file of [fileLength] bytes crossed the runtime hysteresis threshold. */
    fun needsRuntimeTrim(fileLength: Long): Boolean = fileLength > RUNTIME_TRIM_THRESHOLD_BYTES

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

    /**
     * Trims [file] in place to at most [maxBytes] bytes using [RandomAccessFile],
     * reading only the final [maxBytes] bytes into memory rather than loading the
     * entire file. Preserves the same newline-boundary rule as [trimTail] and writes
     * through a sibling temporary file before replacing [file].
     *
     * Returns true when [file] was trimmed and replaced, false when no trim was
     * needed or replacement failed.
     */
    fun trimFileInPlace(
        file: File,
        maxBytes: Int = MAX_LOG_FILE_BYTES,
    ): Boolean {
        if (maxBytes <= 0 || !file.exists()) {
            return false
        }
        val tailSlice = readTailSlice(file, maxBytes) ?: return false
        val writeOffset = findLineBoundaryOffset(tailSlice.bytes, tailSlice.length)
        val writeLength = tailSlice.length - writeOffset
        return writeTempAndReplace(file, tailSlice.bytes, writeOffset, writeLength)
    }

    private class TailSlice(
        val bytes: ByteArray,
        val length: Int,
    )

    private fun readTailSlice(
        file: File,
        maxBytes: Int,
    ): TailSlice? {
        RandomAccessFile(file, "r").use { raf ->
            val fileLength = raf.length()
            if (fileLength <= maxBytes.toLong()) {
                return null
            }
            val tail = ByteArray(maxBytes)
            raf.seek(fileLength - maxBytes.toLong())
            var total = 0
            while (total < maxBytes) {
                val read = raf.read(tail, total, maxBytes - total)
                if (read <= 0) break
                total += read
            }
            return TailSlice(tail, total)
        }
    }

    private fun findLineBoundaryOffset(
        bytes: ByteArray,
        length: Int,
    ): Int {
        var sliceStart = 0
        while (sliceStart < length && bytes[sliceStart] != '\n'.code.toByte()) {
            sliceStart++
        }
        return if (sliceStart < length) sliceStart + 1 else 0
    }

    private fun writeTempAndReplace(
        file: File,
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Boolean {
        val parent = file.parentFile
        val tmpFile = if (parent != null) File(parent, "${file.name}.tmp") else File("${file.path}.tmp")
        var replaced = false
        try {
            FileOutputStream(tmpFile).use { out ->
                out.write(bytes, offset, length)
                out.flush()
            }
            replaced = tmpFile.renameTo(file)
            if (!replaced && file.delete()) {
                replaced = tmpFile.renameTo(file)
            }
            return replaced
        } finally {
            if (!replaced && tmpFile.exists()) {
                tmpFile.delete()
            }
        }
    }
}
