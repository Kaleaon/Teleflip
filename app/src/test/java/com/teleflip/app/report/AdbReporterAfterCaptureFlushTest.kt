// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * After-capture flush trigger (spec §6 step 3) and async/bounded I/O
 * regressions, split out of [AdbReporterTest] — that class sits at the
 * detekt TooManyFunctions edge, the same reason `MediaViewerDialogVideoResumeTest`
 * split out of `MediaViewerDialogTest`. `setUp` mirrors [AdbReporterTest]:
 * [AdbReporter.resetForTest] leaves the trigger a no-op, so each test installs
 * its own recording trigger.
 */
class AdbReporterAfterCaptureFlushTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var testLogFile: File

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
    }

    @Test
    fun testReportErrorTriggersAfterCaptureFlush() {
        var calls = 0
        AdbReporter.afterCaptureFlush = { calls++ }
        AdbReporter.reportError("C1", "First", throwable = null)
        AdbReporter.awaitWorkerForTest()
        assertEquals(1, calls)
        // The recording trigger sends nothing: the report stays
        // queued for the real flush.
        assertEquals(1, AdbReporter.pendingReportCount())
    }

    @Test
    fun testReportCrashTriggersAfterCaptureFlush() {
        var calls = 0
        AdbReporter.afterCaptureFlush = { calls++ }
        AdbReporter.reportCrash("Thread: test", RuntimeException("boom"))
        assertEquals(1, calls)
        assertEquals(1, AdbReporter.pendingReportCount())
    }

    @Test
    fun testReportInfoWarningAndPopupDoNotTriggerAfterCaptureFlush() {
        var calls = 0
        AdbReporter.afterCaptureFlush = { calls++ }
        AdbReporter.reportInfo("C1", "hello")
        AdbReporter.reportWarning("C1", "careful")
        AdbReporter.reportPopup("C1", "popup")
        AdbReporter.awaitWorkerForTest()
        assertEquals(0, calls)
    }

    @Test
    fun testReportErrorRecordsBreadcrumbImmediatelyAndPersistsAsync() {
        AdbReporter.reportError("AsyncComp", "Async error message", throwable = null)
        // Breadcrumb is recorded synchronously on the calling thread.
        assertTrue(
            AdbReporter.breadcrumbsSnapshot().any { it.contains("capture: ERROR in AsyncComp") },
        )
        AdbReporter.awaitWorkerForTest()
        assertEquals(1, AdbReporter.pendingReportCount())
        assertTrue(testLogFile.readText().contains("[ERROR] [AsyncComp] Async error message"))
    }

    @Test
    fun testReportCrashPersistsSynchronouslyWithoutTrimmingOversizedLog() {
        // Drain setLogFile's async startup trim before seeding: it runs
        // on the worker, so seeding first races it — the trim can land
        // after the seed and shrink the file under sizeBeforeCrash
        // (CI #1879: 1 of 4452 tests failed exactly there).
        AdbReporter.awaitWorkerForTest()
        // Seed an oversized file after setLogFile so startup trim does not shrink it first.
        val payload = "A".repeat(1024) + "\n"
        testLogFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            repeat(300) { writer.write(payload) }
        }
        val sizeBeforeCrash = testLogFile.length()
        assertTrue(sizeBeforeCrash > LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES)

        // reportCrash must persist synchronously without calling awaitWorkerForTest()
        // and must NOT trim the log file on the dying thread.
        AdbReporter.reportCrash("CrashThread", IllegalStateException("fatal boom"))

        assertEquals(1, AdbReporter.pendingReportCount())
        assertTrue(
            "reportCrash should append synchronously without running a trim rewrite",
            testLogFile.length() > sizeBeforeCrash,
        )
        assertTrue(testLogFile.readText().contains("[FATAL CRASH] [CrashThread] fatal boom"))
    }

    @Test
    fun testRuntimeDrainTrimsLogPastHysteresisThreshold() {
        val longMsg = "X".repeat(1024)
        // Write > 320 KiB via async reportInfo() calls so drainQueue() crosses RUNTIME_TRIM_THRESHOLD_BYTES.
        repeat(300) { i ->
            AdbReporter.reportInfo("RuntimeTrim", "line-$i-$longMsg")
        }
        AdbReporter.awaitWorkerForTest()
        AdbReporter.awaitWorkerForTest()

        assertTrue(
            "Runtime log must stay bounded at <= RUNTIME_TRIM_THRESHOLD_BYTES, was ${testLogFile.length()}",
            testLogFile.length() <= LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES,
        )
        val recent = AdbReporter.getRecentLogs(5)
        assertTrue("Newest runtime log line must survive trim", recent.last().contains("line-299-"))

        // Crossing RUNTIME_TRIM_THRESHOLD_BYTES on a single drain trims back to <= MAX_LOG_FILE_BYTES.
        val triggerFile = tempFolder.newFile("runtime_trigger.log")
        AdbReporter.setLogFile(triggerFile)
        AdbReporter.awaitWorkerForTest()
        triggerFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            repeat(260) { i ->
                writer.write("[2026-12-04 03:30:00.000] [INFO] [Seed] seed-$i-$longMsg\n")
            }
        }
        assertTrue(triggerFile.length() > LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES)
        AdbReporter.reportInfo("RuntimeTrim", "trigger-line")
        AdbReporter.awaitWorkerForTest()
        AdbReporter.awaitWorkerForTest()

        assertTrue(
            "Crossing runtime threshold must trim back to <= MAX_LOG_FILE_BYTES, was ${triggerFile.length()}",
            triggerFile.length() <= LogFileCap.MAX_LOG_FILE_BYTES,
        )
        assertTrue(AdbReporter.getRecentLogs(2).last().contains("trigger-line"))
    }

    @Test
    fun testSetLogFileSkipsReattachForSamePathAndTrimsAsync() {
        val oversized = tempFolder.newFile("startup_oversized.log")
        oversized.bufferedWriter(Charsets.UTF_8).use { writer ->
            for (i in 1..6000) {
                writer.write("[2026-12-04 03:30:00.000] [INFO] [Startup] Line $i\n")
            }
        }
        assertTrue(oversized.length() > LogFileCap.MAX_LOG_FILE_BYTES)

        AdbReporter.setLogFile(oversized)
        // Second call with the same path is a fast no-op.
        AdbReporter.setLogFile(File(oversized.absolutePath))
        AdbReporter.awaitWorkerForTest()

        assertTrue(oversized.length() <= LogFileCap.MAX_LOG_FILE_BYTES)
        assertTrue(oversized.readText(Charsets.UTF_8).endsWith("Line 6000\n"))
    }
}
