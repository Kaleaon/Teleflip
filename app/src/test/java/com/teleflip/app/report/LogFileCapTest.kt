// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LogFileCapTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testNeedsRuntimeTrimBoundary() {
        assertFalse(LogFileCap.needsRuntimeTrim(LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES.toLong()))
        assertTrue(LogFileCap.needsRuntimeTrim(LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES.toLong() + 1))
    }

    @Test
    fun testTrimFileInPlaceOversizedMultiMegabyteFile() {
        val file = tempFolder.newFile("multi_mb_teleflip_reports.log")
        val totalLines = 80_000
        file.bufferedWriter(Charsets.UTF_8).use { writer ->
            for (i in 1..totalLines) {
                writer.write("[2026-12-04 03:30:00.000] [INFO] [T] Line number $i\n")
            }
        }
        assertTrue("Seeded file must exceed 4 MiB", file.length() > 4L * 1024 * 1024)

        val startNs = System.nanoTime()
        val trimmed = LogFileCap.trimFileInPlace(file)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue(trimmed)
        assertTrue("Trimmed file must fit MAX_LOG_FILE_BYTES", file.length() <= LogFileCap.MAX_LOG_FILE_BYTES)
        assertFalse("Temporary trim file must not be left behind", File(file.parentFile, "${file.name}.tmp").exists())
        val text = file.readText(Charsets.UTF_8)
        assertTrue("Trimmed file must start at a line boundary", text.startsWith("[2026-12-04"))
        assertTrue("Last line must survive", text.endsWith("Line number $totalLines\n"))
        assertTrue("Bounded RandomAccessFile trim should be fast, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun testTrimFileInPlaceNewlineLessOversizedFile() {
        val file = tempFolder.newFile("no_newline_oversized.log")
        val content = ByteArray(LogFileCap.MAX_LOG_FILE_BYTES + 1024) { 'Z'.code.toByte() }
        file.writeBytes(content)

        assertTrue(LogFileCap.trimFileInPlace(file))
        assertEquals(LogFileCap.MAX_LOG_FILE_BYTES.toLong(), file.length())
        assertTrue(file.readBytes().all { it == 'Z'.code.toByte() })
        assertFalse(File(file.parentFile, "${file.name}.tmp").exists())
    }

    @Test
    fun testTrimFileInPlaceUnderCapOrMissingReturnsFalse() {
        val missing = File(tempFolder.root, "does_not_exist.log")
        assertFalse(LogFileCap.trimFileInPlace(missing))

        val small = tempFolder.newFile("small.log")
        val original = "Alpha\nBeta\nGamma\n"
        small.writeText(original, Charsets.UTF_8)
        assertFalse(LogFileCap.trimFileInPlace(small))
        assertEquals(original, small.readText(Charsets.UTF_8))
    }

    @Test
    fun testTrimFileInPlaceExactCapReturnsFalseAndLeavesFileIntact() {
        val exact = tempFolder.newFile("exact_cap.log")
        val content = ByteArray(LogFileCap.MAX_LOG_FILE_BYTES) { 'x'.code.toByte() }
        exact.writeBytes(content)

        assertFalse(LogFileCap.trimFileInPlace(exact))
        assertEquals(LogFileCap.MAX_LOG_FILE_BYTES.toLong(), exact.length())
        assertTrue(exact.readBytes().contentEquals(content))
        assertFalse(File(exact.parentFile, "${exact.name}.tmp").exists())
    }

    @Test
    fun testTrimFileInPlaceEmptyFileReturnsFalseAndLeavesFileIntact() {
        val empty = tempFolder.newFile("empty.log")
        assertEquals(0L, empty.length())

        assertFalse(LogFileCap.trimFileInPlace(empty))
        assertEquals(0L, empty.length())
        assertFalse(File(empty.parentFile, "${empty.name}.tmp").exists())
    }
}
