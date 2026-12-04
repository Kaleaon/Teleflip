// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogFileCapTest {
    private fun numberedLines(count: Int): ByteArray {
        val text =
            buildString {
                for (i in 1..count) {
                    append("[2026-12-04 03:30:00.000] [INFO] [T] Line number $i\n")
                }
            }
        return text.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun testUnderCapReturnedUnchanged() {
        val bytes = "Alpha\nBeta\nGamma\n".toByteArray(Charsets.UTF_8)
        assertArrayEquals(bytes, LogFileCap.trimTail(bytes))
        assertTrue(!LogFileCap.needsTrim(bytes.size.toLong()))
    }

    @Test
    fun testExactlyAtCapReturnedUnchanged() {
        val bytes = ByteArray(LogFileCap.MAX_LOG_FILE_BYTES) { 'x'.code.toByte() }
        assertArrayEquals(bytes, LogFileCap.trimTail(bytes))
        assertTrue(!LogFileCap.needsTrim(bytes.size.toLong()))
    }

    @Test
    fun testEmptyInputReturnedUnchanged() {
        val bytes = ByteArray(0)
        assertArrayEquals(bytes, LogFileCap.trimTail(bytes))
    }

    @Test
    fun testOverCapKeepsLastLinesWhole() {
        val bytes = numberedLines(5000)
        assertTrue(bytes.size > LogFileCap.MAX_LOG_FILE_BYTES)
        val trimmed = LogFileCap.trimTail(bytes)
        assertTrue(trimmed.size <= LogFileCap.MAX_LOG_FILE_BYTES)
        val text = trimmed.toString(Charsets.UTF_8)
        assertTrue("Trimmed tail must start at a line boundary", text.startsWith("[2026-12-04"))
        assertTrue("Last line must survive", text.endsWith("Line number 5000\n"))
        for (line in text.lines().filter { it.isNotEmpty() }) {
            assertTrue(
                "Every kept line must be a whole log line: $line",
                line.matches(Regex("""\[\d{4}-\d{2}-\d{2} .* Line number \d+""")),
            )
        }
    }

    @Test
    fun testOverCapWithoutNewlineKeepsLastBytes() {
        val bytes = ByteArray(LogFileCap.MAX_LOG_FILE_BYTES + 100) { 'A'.code.toByte() }
        val trimmed = LogFileCap.trimTail(bytes)
        assertEquals(LogFileCap.MAX_LOG_FILE_BYTES, trimmed.size)
        assertTrue(trimmed.all { it == 'A'.code.toByte() })
    }

    @Test
    fun testNeedsTrimBoundary() {
        assertTrue(!LogFileCap.needsTrim(LogFileCap.MAX_LOG_FILE_BYTES.toLong()))
        assertTrue(LogFileCap.needsTrim(LogFileCap.MAX_LOG_FILE_BYTES.toLong() + 1))
    }
}
