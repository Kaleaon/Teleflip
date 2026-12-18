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
 * Breadcrumb wiring on [AdbReporter] (crash-report port P-04,
 * spec §5.3): recorded breadcrumbs attach to the captured report,
 * and [AdbReporter.resetForTest] clears the ring. Split out of
 * [AdbReporterTest] the same way [AdbReporterInstallTest] was —
 * that class sits at the detekt TooManyFunctions edge.
 */
class AdbReporterBreadcrumbsTest {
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
    fun testRecordBreadcrumbAttachesToQueuedReport() {
        AdbReporter.recordBreadcrumb("lifecycle", "app start")
        AdbReporter.reportError("ErrorComponent", "Error for queue", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        val report = queued[0]
        // The trail leads with the recorded breadcrumb and closes
        // with the capture itself (spec §5.3).
        assertEquals(2, report.breadcrumbs.size)
        assertTrue(report.breadcrumbs[0].contains("lifecycle: app start"))
        assertTrue(report.breadcrumbs[1].contains("capture: ERROR in ErrorComponent"))
        // The fingerprint is computed at capture (spec §5.5).
        assertEquals(CrashFingerprint.LENGTH, report.fingerprint.length)
        assertTrue(report.fingerprint.matches(Regex("[0-9a-f]{24}")))
        assertEquals(1, report.occurrenceCount)
    }

    @Test
    fun testResetForTestClearsBreadcrumbs() {
        AdbReporter.recordBreadcrumb("lifecycle", "app start")
        AdbReporter.resetForTest()
        AdbReporter.setLogFile(testLogFile)
        AdbReporter.reportError("ErrorComponent", "Error for queue", throwable = null)
        AdbReporter.awaitWorkerForTest()

        val queued = ReportQueue(tempFolder.root).pending()
        assertEquals(1, queued.size)
        // Only the capture breadcrumb survives the reset.
        assertEquals(1, queued[0].breadcrumbs.size)
        assertTrue(queued[0].breadcrumbs[0].contains("capture: ERROR in ErrorComponent"))
    }
}
