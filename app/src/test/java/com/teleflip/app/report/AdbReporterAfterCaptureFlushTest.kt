// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * After-capture flush trigger (spec §6 step 3), split out of
 * [AdbReporterTest] — that class sits at the detekt TooManyFunctions
 * edge, the same reason `MediaViewerDialogVideoResumeTest` split out
 * of `MediaViewerDialogTest`. `setUp` mirrors [AdbReporterTest]:
 * [AdbReporter.resetForTest] leaves the trigger a no-op, so each
 * test installs its own recording trigger.
 */
class AdbReporterAfterCaptureFlushTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        val testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
    }

    @Test
    fun testReportErrorTriggersAfterCaptureFlush() {
        var calls = 0
        AdbReporter.afterCaptureFlush = { calls++ }
        AdbReporter.reportError("C1", "First", throwable = null)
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
        assertEquals(0, calls)
    }
}
