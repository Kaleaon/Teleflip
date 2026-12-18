package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class AdbReporterLogTailingTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
    }

    @Test
    fun testOverTenMegabyteLogFileReverseReading() {
        val largeFile = tempFolder.newFile("over_10mb_teleflip_reports.log")
        // Attach before writing and wait for setLogFile's async startup trim to finish so it
        // cannot race and shrink the >10MB file after we populate it.
        AdbReporter.setLogFile(largeFile)
        AdbReporter.awaitWorkerForTest()

        val totalLines = 160_000
        largeFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            for (i in 1..totalLines) {
                writer.write("[2026-12-12 10:00:00.000] [INFO] [LargeTest] Historical entry number $i\n")
            }
        }
        assertTrue(
            "Log file should exceed 10MB before tailing, was ${largeFile.length()} bytes",
            largeFile.length() > 10L * 1024 * 1024,
        )

        val startTime = System.currentTimeMillis()
        val recent = AdbReporter.getRecentLogs(30)
        val duration = System.currentTimeMillis() - startTime

        assertEquals(30, recent.size)
        for (idx in recent.indices) {
            val expectedLineNumber = totalLines - 30 + 1 + idx
            assertTrue(
                "Expected line $expectedLineNumber at index $idx, got: ${recent[idx]}",
                recent[idx].contains("Historical entry number $expectedLineNumber"),
            )
        }
        assertTrue("Reverse tailing a >10MB file should take under 1000ms, took $duration ms", duration < 1000)
    }

    @Test
    fun testMultibyteUtf8SplitAcrossExactBlockBoundary() {
        val utf8File = tempFolder.newFile("utf8_exact_boundary.log")
        AdbReporter.setLogFile(utf8File)

        // Place a 4-byte emoji and 3-byte CJK sequence so the 4096-byte block edge from EOF
        // lands right inside the multi-byte characters.
        val tailAfterEmoji = "T".repeat(4094) + "\n"
        val multiByteLine = "Prefix 日本語テスト 📱🚀💬🔥 Suffix"
        utf8File.writeText("Header\n$multiByteLine\n$tailAfterEmoji", Charsets.UTF_8)

        val recent = AdbReporter.getRecentLogs(2)
        assertEquals(2, recent.size)
        assertEquals(multiByteLine, recent[0])
        assertEquals("T".repeat(4094), recent[1])
        assertTrue("Decoded UTF-8 must not contain replacement chars", !recent[0].contains('\uFFFD'))
    }

    @Test
    fun testTruncatedLogFileReturnsNoErrorsRecorded() {
        val file = tempFolder.newFile("truncated.log")
        AdbReporter.setLogFile(file)
        AdbReporter.reportInfo("TruncateTest", "Before truncation")
        assertEquals(1, AdbReporter.getRecentLogs(10).size)

        RandomAccessFile(file, "rw").use { it.setLength(0L) }

        val afterTruncate = AdbReporter.getRecentLogs(10)
        assertEquals(listOf("No errors recorded."), afterTruncate)
    }

    @Test
    fun testCrlfLineEndingsReverseReading() {
        val crlfFile = tempFolder.newFile("crlf.log")
        AdbReporter.setLogFile(crlfFile)
        crlfFile.writeText("First\r\nSecond\r\nThird\r\nFourth\r\n", Charsets.UTF_8)

        val recent = AdbReporter.getRecentLogs(2)
        assertEquals(listOf("Third", "Fourth"), recent)
    }
}
