package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AdbReporterTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var testLogFile: File

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
    }

    private fun setLogFile(file: File) {
        AdbReporter.setLogFile(file)
    }

    @Test
    fun testReportInfoFormatAndFileWriting() {
        AdbReporter.reportInfo("TestComponent", "This is an info log message")

        val logs = AdbReporter.getRecentLogs(10)
        assertEquals(1, logs.size)
        val logLine = logs[0]
        assertTrue(
            "Log line format should match date pattern and header brackets: $logLine",
            logLine.matches(
                Regex(
                    """\[\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}\] """ +
                        """\[INFO\] \[TestComponent\] This is an info log message""",
                ),
            ),
        )
    }

    @Test
    fun testReportErrorWithoutThrowableDoesNotAppendExtraNewlines() {
        AdbReporter.reportError("ErrorComponent", "Error occurred without exception", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val rawContent = testLogFile.readText()
        val lines = rawContent.split("\n")
        // File content for single error without throwable should be "$logLine\n" ending in one newline
        assertEquals("Error without throwable should produce exactly 1 log line", 2, lines.size)
        assertEquals("", lines[1]) // lines[1] after split by \n is empty string trailing newline
        assertTrue(lines[0].contains("[ERROR] [ErrorComponent] Error occurred without exception"))
    }

    @Test
    fun testReportErrorWithThrowable() {
        val exception = RuntimeException("Test exception message")
        AdbReporter.reportError("ErrorComponent", "Error occurred with exception", throwable = exception)
        AdbReporter.awaitWorkerForTest()

        val rawContent = testLogFile.readText()
        assertTrue(rawContent.contains("[ERROR] [ErrorComponent] Error occurred with exception"))
    }

    @Test
    fun testReportPopupInfoAndError() {
        AdbReporter.reportPopup("SourcePopup", "Popup message info", isError = false)
        AdbReporter.reportPopup("SourcePopup", "Popup message error", isError = true)

        val logs = AdbReporter.getRecentLogs(10)
        assertEquals(2, logs.size)
        assertTrue(logs[0].contains("[INFO_POPUP] [SourcePopup] Popup message info"))
        assertTrue(logs[1].contains("[ERROR_POPUP] [SourcePopup] Popup message error"))
    }

    @Test
    fun testReportCrash() {
        val crashException = IllegalStateException("Fatal crash error")
        AdbReporter.reportCrash("MainThreadContext", crashException)

        val rawContent = testLogFile.readText()
        assertTrue(rawContent.contains("[FATAL CRASH] [MainThreadContext] Fatal crash error"))
    }

    @Test
    fun testReportErrorEnqueuesBugReport() {
        AdbReporter.reportError("ErrorComponent", "Error for queue", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        val report = queued[0]
        assertEquals(ReportKind.ERROR, report.kind)
        assertEquals("ErrorComponent", report.component)
        assertEquals("Error for queue", report.message)
        assertTrue(report.appVersion.isNotEmpty())
        assertTrue(report.appVersionCode > 0)
        assertTrue(report.deviceModel.isNotEmpty())
        assertTrue(report.logTail.any { it.contains("[ERROR] [ErrorComponent] Error for queue") })
    }

    @Test
    fun testReportCrashEnqueuesBugReportWithStackTrace() {
        val crashException = IllegalStateException("Crash for queue")
        AdbReporter.reportCrash("MainThread", crashException)

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        val report = queued[0]
        assertEquals(ReportKind.CRASH, report.kind)
        assertEquals("MainThread", report.component)
        assertEquals("Crash for queue", report.message)
        assertTrue(report.stackTrace?.contains("IllegalStateException") == true)
    }

    @Test
    fun testReportInfoDoesNotEnqueue() {
        AdbReporter.reportInfo("InfoComponent", "Just info")
        AdbReporter.flush()

        assertTrue(ReportQueue(tempFolder.root).pending().isEmpty())
    }

    @Test
    fun testEnqueuedReportCarriesLogTail() {
        AdbReporter.reportInfo("TailComponent", "Before the error")
        AdbReporter.reportError("ErrorComponent", "Error with tail", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        val tail = queued[0].logTail
        assertTrue(tail.any { it.contains("[INFO] [TailComponent] Before the error") })
        assertTrue(tail.any { it.contains("[ERROR] [ErrorComponent] Error with tail") })
    }

    @Test
    fun testEnqueuedReportRedactsPhoneNumber() {
        AdbReporter.reportError("ErrorComponent", "Login failed for +15551234567", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        assertEquals("Login failed for +***", queued[0].message)
        assertTrue(queued[0].logTail.none { it.contains("+15551234567") })
    }

    @Test
    fun testReportErrorWithoutQueueDoesNotThrow() {
        AdbReporter.resetForTest()
        AdbReporter.reportError("ErrorComponent", "No queue configured", throwable = null)
        AdbReporter.awaitWorkerForTest()

        assertTrue(!File(tempFolder.root, ReportQueue.QUEUE_FILE_NAME).exists())
    }

    @Test
    fun testGetRecentLogsLimitAndMissingFile() {
        for (i in 1..10) {
            AdbReporter.reportInfo("Component$i", "Message $i")
        }

        val recentThree = AdbReporter.getRecentLogs(3)
        assertEquals(3, recentThree.size)
        assertTrue(recentThree[0].contains("Message 8"))
        assertTrue(recentThree[1].contains("Message 9"))
        assertTrue(recentThree[2].contains("Message 10"))

        setLogFile(File(tempFolder.root, "non_existent_file.log"))
        val missingLogs = AdbReporter.getRecentLogs()
        assertEquals(1, missingLogs.size)
        assertEquals("No errors recorded.", missingLogs[0])
    }

    @Test
    fun testPrivateFormatLogLineHelper() {
        val method =
            AdbReporter::class.java.getDeclaredMethod(
                "formatLogLine",
                String::class.java,
                String::class.java,
                String::class.java,
            )
        method.isAccessible = true
        val formatted = method.invoke(AdbReporter, "TEST_LEVEL", "TestComp", "TestMsg") as String
        assertTrue(formatted.matches(Regex("""\[\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}\] \[TEST_LEVEL\] \[TestComp\] TestMsg""")))
    }

    @Test
    fun testAsyncLoggingAndFlush() {
        AdbReporter.reportInfo("TestComponent", "Info message 1")
        AdbReporter.reportWarning("TestComponent", "Warning message 2")
        AdbReporter.reportPopup("TestPopup", "Popup message 3", false)

        // Force flush to ensure worker queue processes items
        AdbReporter.flush()

        val logs = AdbReporter.getRecentLogs(10)
        assertEquals(3, logs.size)
        assertTrue(logs[0].contains("[INFO] [TestComponent] Info message 1"))
        assertTrue(logs[1].contains("[WARN] [TestComponent] Warning message 2"))
        assertTrue(logs[2].contains("[INFO_POPUP] [TestPopup] Popup message 3"))
    }

    @Test
    fun testReportErrorSynchronousFlush() {
        AdbReporter.reportInfo("AsyncComp", "Pending info line")

        // reportError offloads flushing and enqueueing onto workerExecutor
        val exception = RuntimeException("Test Error")
        AdbReporter.reportError("ErrorComponent", "Fatal issue occurred", exception)
        AdbReporter.awaitWorkerForTest()

        val lines = testLogFile.readLines().filter { it.isNotBlank() }
        assertTrue(lines.any { it.contains("[INFO] [AsyncComp] Pending info line") })
        assertTrue(lines.any { it.contains("[ERROR] [ErrorComponent] Fatal issue occurred") })
        assertTrue(lines.any { it.contains("Test Error") })
    }

    @Test
    fun testReportCrashSynchronousFlush() {
        AdbReporter.reportInfo("CrashContext", "Before crash log")

        val crashException = IllegalStateException("Critical crash test")
        AdbReporter.reportCrash("MainThread", crashException)

        val lines = testLogFile.readLines().filter { it.isNotBlank() }
        assertTrue(lines.any { it.contains("[INFO] [CrashContext] Before crash log") })
        assertTrue(lines.any { it.contains("[FATAL CRASH] [MainThread] Critical crash test") })
        assertTrue(lines.any { it.contains("Critical crash test") })
    }

    @Test
    fun testConcurrentLoggingThreadSafety() {
        val threadCount = 10
        val logsPerThread = 50
        val latch = CountDownLatch(threadCount)

        for (i in 0 until threadCount) {
            val threadId = i
            Thread {
                try {
                    for (j in 0 until logsPerThread) {
                        if (j % 10 == 0) {
                            AdbReporter.reportError("Thread-$threadId", "Error at iteration $j")
                        } else {
                            AdbReporter.reportInfo("Thread-$threadId", "Info at iteration $j")
                        }
                    }
                } finally {
                    latch.countDown()
                }
            }.start()
        }

        assertTrue("Threads timed out", latch.await(5, TimeUnit.SECONDS))

        AdbReporter.awaitWorkerForTest()
        AdbReporter.flush()

        val lines = testLogFile.readLines().filter { it.isNotBlank() }
        // Verify total lines equal expected count (each info/error produces formatted lines)
        assertTrue("Log count (${lines.size}) should be at least total entries", lines.size >= threadCount * logsPerThread)
    }

    @Test
    fun testGetRecentLogsFlushesAndLimitsOutput() {
        for (i in 1..50) {
            AdbReporter.reportInfo("Batch", "Message $i")
        }

        val recent = AdbReporter.getRecentLogs(15)
        assertEquals(15, recent.size)
        assertTrue(recent.first().contains("Message 36"))
        assertTrue(recent.last().contains("Message 50"))
    }

    @Test
    fun testEmptyLogFileReturnsNoErrorsRecorded() {
        val emptyFile = tempFolder.newFile("empty.log")
        AdbReporter.setLogFile(emptyFile)
        val logs = AdbReporter.getRecentLogs(10)
        assertEquals(1, logs.size)
        assertEquals("No errors recorded.", logs[0])
    }

    @Test
    fun testZeroOrNegativeMaxLinesReturnsEmptyList() {
        AdbReporter.reportInfo("Comp", "Message 1")
        assertEquals(emptyList<String>(), AdbReporter.getRecentLogs(0))
        assertEquals(emptyList<String>(), AdbReporter.getRecentLogs(-5))
    }

    @Test
    fun testMultiMegabyteLogFileReverseReading() {
        val largeFile = tempFolder.newFile("large_teleflip_reports.log")
        largeFile.bufferedWriter().use { writer ->
            for (i in 1..50000) {
                writer.write("[2026-10-19 10:00:00.000] [INFO] [LargeTest] Historical line number $i\n")
            }
        }
        assertTrue("Large log file should be > 2MB", largeFile.length() > 2 * 1024 * 1024)
        AdbReporter.setLogFile(largeFile)

        val startTime = System.currentTimeMillis()
        val recent = AdbReporter.getRecentLogs(20)
        val duration = System.currentTimeMillis() - startTime

        assertEquals(20, recent.size)
        assertTrue("First line should be line 49981", recent.first().contains("Historical line number 49981"))
        assertTrue("Last line should be line 50000", recent.last().contains("Historical line number 50000"))
        assertTrue("Reverse block reading multi-MB file should take under 500ms, took $duration ms", duration < 500)
    }

    @Test
    fun testSetLogFileTrimsOversizedLogToCap() {
        val oversized = tempFolder.newFile("oversized_teleflip_reports.log")
        oversized.bufferedWriter().use { writer ->
            for (i in 1..5000) {
                writer.write("[2026-12-04 03:30:00.000] [INFO] [TrimTest] Historical line number $i\n")
            }
        }
        assertTrue("Oversized log file should exceed the cap", oversized.length() > LogFileCap.MAX_LOG_FILE_BYTES)
        AdbReporter.setLogFile(oversized)
        AdbReporter.awaitWorkerForTest()

        assertTrue("Trimmed log file must fit the cap", oversized.length() <= LogFileCap.MAX_LOG_FILE_BYTES)
        val lines = oversized.readLines().filter { it.isNotBlank() }
        assertTrue("Trimmed log must keep the newest lines", lines.last().contains("Historical line number 5000"))
        assertTrue("Trimmed log must start at a line boundary", lines.first().startsWith("[2026-12-04"))
    }

    @Test
    fun testLinesExceedingBlockBoundarySize() {
        val largeLineFile = tempFolder.newFile("large_lines.log")
        val longString1 = "A".repeat(10000)
        val longString2 = "B".repeat(12000)
        largeLineFile.writeText("Short line 1\n$longString1\nShort line 2\n$longString2\nShort line 3\n")
        AdbReporter.setLogFile(largeLineFile)

        val recent = AdbReporter.getRecentLogs(3)
        assertEquals(3, recent.size)
        assertEquals("Short line 2", recent[0])
        assertEquals(longString2, recent[1])
        assertEquals("Short line 3", recent[2])
    }

    @Test
    fun testMultibyteUtf8CharactersAcrossBlockBoundaries() {
        val utf8File = tempFolder.newFile("utf8_test.log")
        val padding = "X".repeat(4090)
        val emojiLine = "Emoji test: 📱 🚀 💬 Teleflip"
        utf8File.writeText("Line 1\n$padding\n$emojiLine\nLine 3\n")
        AdbReporter.setLogFile(utf8File)

        val recent = AdbReporter.getRecentLogs(2)
        assertEquals(2, recent.size)
        assertEquals(emojiLine, recent[0])
        assertEquals("Line 3", recent[1])
    }

    @Test
    fun testFileWithoutNewlines() {
        val noNewlineFile = tempFolder.newFile("no_newline.log")
        noNewlineFile.writeText("Single line log entry without trailing newline")
        AdbReporter.setLogFile(noNewlineFile)

        val recent = AdbReporter.getRecentLogs(10)
        assertEquals(1, recent.size)
        assertEquals("Single line log entry without trailing newline", recent[0])
    }

    @Test
    fun testFileWithAndWithoutTrailingNewline() {
        val fileWithTrailing = tempFolder.newFile("trailing_newline.log")
        fileWithTrailing.writeText("Alpha\nBeta\nGamma\n")
        AdbReporter.setLogFile(fileWithTrailing)
        val recentWith = AdbReporter.getRecentLogs(2)
        assertEquals(listOf("Beta", "Gamma"), recentWith)

        val fileWithoutTrailing = tempFolder.newFile("no_trailing_newline.log")
        fileWithoutTrailing.writeText("Alpha\nBeta\nGamma")
        AdbReporter.setLogFile(fileWithoutTrailing)
        val recentWithout = AdbReporter.getRecentLogs(2)
        assertEquals(listOf("Beta", "Gamma"), recentWithout)
    }

    @Test
    fun testPendingReportsListsEnqueued() {
        AdbReporter.reportError("ErrorComponent", "Queued one", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val pending = AdbReporter.pendingReports()
        assertEquals(1, pending.size)
        assertEquals("Queued one", pending[0].message)
    }

    @Test
    fun testRemoveReportsDropsOnlyNamedId() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.reportError("C2", "Second", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val pending = AdbReporter.pendingReports()
        assertEquals(2, pending.size)
        assertTrue(AdbReporter.removeReports(setOf(pending[0].id)))

        val kept = AdbReporter.pendingReports()
        assertEquals(1, kept.size)
        assertEquals("Second", kept[0].message)
    }

    @Test
    fun testClearQueuedReportsEmptiesQueue() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.awaitWorkerForTest()
        assertEquals(1, AdbReporter.pendingReports().size)

        assertTrue(AdbReporter.clearQueuedReports())
        assertTrue(AdbReporter.pendingReports().isEmpty())
    }

    // Mail-composer send step (queue item 6): the launch re-offer
    // and the Settings entry read the count, send oldest-first, and
    // drop only the report the shell confirms was sent.
    @Test
    fun testPendingReportCountTracksEnqueuedReports() {
        assertEquals(0, AdbReporter.pendingReportCount())

        AdbReporter.reportError("FirstComponent", "First error", throwable = null)
        AdbReporter.awaitWorkerForTest()
        assertEquals(1, AdbReporter.pendingReportCount())

        AdbReporter.reportError("SecondComponent", "Second error", throwable = null)
        AdbReporter.awaitWorkerForTest()
        assertEquals(2, AdbReporter.pendingReportCount())

        AdbReporter.reportInfo("InfoComponent", "Just info")
        AdbReporter.awaitWorkerForTest()
        assertEquals(2, AdbReporter.pendingReportCount())
    }

    @Test
    fun testOldestPendingReportReturnsFirstEnqueued() {
        AdbReporter.reportError("FirstComponent", "First error", throwable = null)
        AdbReporter.reportError("SecondComponent", "Second error", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val oldest = AdbReporter.oldestPendingReport()
        assertTrue(oldest != null)
        assertEquals("FirstComponent", oldest?.component)
        assertEquals("First error", oldest?.message)
    }

    @Test
    fun testDropReportRemovesOnlyThatReport() {
        AdbReporter.reportError("FirstComponent", "First error", throwable = null)
        AdbReporter.reportError("SecondComponent", "Second error", throwable = null)
        AdbReporter.awaitWorkerForTest()
        val firstId = AdbReporter.oldestPendingReport()?.id
        assertTrue(firstId != null)

        assertTrue(AdbReporter.dropReport("no-such-id"))
        assertEquals(2, AdbReporter.pendingReportCount())

        assertTrue(AdbReporter.dropReport(firstId!!))
        assertEquals(1, AdbReporter.pendingReportCount())
        assertEquals("SecondComponent", AdbReporter.oldestPendingReport()?.component)
    }

    @Test
    fun testPendingAccessorsWithoutQueueDoNotThrow() {
        AdbReporter.resetForTest()

        assertEquals(0, AdbReporter.pendingReportCount())
        assertEquals(null, AdbReporter.oldestPendingReport())
        assertTrue(AdbReporter.dropReport("any-id"))
        assertTrue(!File(tempFolder.root, ReportQueue.QUEUE_FILE_NAME).exists())
    }

    // Auto-send flush (queue item 6, step 2): the synchronous core
    // walks the real queue oldest-first through a fake sender; the
    // public no-arg flush runs the same core on the worker thread.
    @Test
    fun testFlushQueuedReportsNowSendsOldestFirstAndDrops() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.reportError("C2", "Second", throwable = null)
        AdbReporter.awaitWorkerForTest()
        val sent = mutableListOf<String>()
        AdbReporter.flushQueuedReportsNow(
            appKey = "test-key",
            send = { report, _, _ ->
                sent.add(report.component)
                SendResult.Sent
            },
        )
        assertEquals(listOf("C1", "C2"), sent)
        assertTrue(AdbReporter.pendingReports().isEmpty())
    }

    @Test
    fun testFlushQueuedReportsNowStopsAtFirstKept() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.reportError("C2", "Second", throwable = null)
        AdbReporter.awaitWorkerForTest()
        var calls = 0
        AdbReporter.flushQueuedReportsNow(
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.KeepQueued
            },
        )
        assertEquals(1, calls)
        assertEquals(2, AdbReporter.pendingReportCount())
    }

    @Test
    fun testFlushQueuedReportsNowBlankKeyKeepsQueue() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.awaitWorkerForTest()
        // Default (real) sender: a blank key is the rollback valve —
        // no connection is opened, the report stays queued.
        AdbReporter.flushQueuedReportsNow(appKey = "")
        assertEquals(1, AdbReporter.pendingReportCount())
    }

    @Test
    fun testFlushQueuedReportsNowRejected422LogsLocallyAndKeeps() {
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.awaitWorkerForTest()
        AdbReporter.flushQueuedReportsNow(
            appKey = "test-key",
            send = { _, _, _ -> SendResult.KeepQueuedRejected },
        )
        assertEquals(1, AdbReporter.pendingReportCount())
        val logs = AdbReporter.getRecentLogs(10)
        assertTrue(logs.any { it.contains("[INFO] [ReportFlush]") && it.contains("422") })
    }
}
