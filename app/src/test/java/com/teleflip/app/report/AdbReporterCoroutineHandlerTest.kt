// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Crash-report port (P-05, spec §5.6): a failing child coroutine on a
 * scope carrying [CoroutineFailureHandler] lands an ERROR report with
 * its component — the spec §6 step 5 test. `setUp` mirrors
 * [AdbReporterTest]: [AdbReporter.resetForTest] leaves the
 * after-capture flush a no-op, so no test capture fires a real send.
 */
class AdbReporterCoroutineHandlerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var testLogFile: File

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
    }

    private fun failingScope(component: String): CoroutineScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineFailureHandler.handler(component),
        )

    /** The handler runs on the failing thread during completion, but poll briefly — never assume the schedule. */
    private fun awaitReport(timeoutMs: Long = 2000L): BugReport? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val reports = AdbReporter.pendingReports()
            if (reports.isNotEmpty()) return reports[0]
            Thread.sleep(50)
        }
        return AdbReporter.pendingReports().firstOrNull()
    }

    @Test
    fun testFailingChildCapturesErrorReportWithComponent() {
        val scope = failingScope("TestScope")
        val child = scope.launch { throw IllegalStateException("boom") }
        runBlocking {
            try {
                child.join()
            } catch (_: IllegalStateException) {
                // Expected: join rethrows the child's failure.
            }
        }
        val report = awaitReport()
        assertTrue("A failing child should enqueue one report", report != null)
        assertEquals(1, AdbReporter.pendingReportCount())
        assertEquals(ReportKind.ERROR, report!!.kind)
        assertEquals("TestScope", report.component)
        assertEquals("Coroutine failure: IllegalStateException", report.message)
        assertTrue(report.stackTrace?.contains("IllegalStateException") == true)
        assertTrue(report.fingerprint.isNotEmpty())
        scope.cancel()
    }

    @Test
    fun testScopeStaysUsableAfterChildFailure() {
        val scope = failingScope("TestScope")
        val failed = scope.launch { throw IllegalStateException("boom") }
        runBlocking {
            try {
                failed.join()
            } catch (_: IllegalStateException) {
                // Expected: join rethrows the child's failure.
            }
        }
        AdbReporter.awaitWorkerForTest()
        assertEquals(1, AdbReporter.pendingReportCount())
        // SupervisorJob semantics are unchanged by the handler: a
        // sibling launched after the failure still runs.
        val latch = CountDownLatch(1)
        scope.launch { latch.countDown() }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals(1, AdbReporter.pendingReportCount())
        scope.cancel()
    }

    @Test
    fun testHandlerMessageUsesExceptionSimpleName() {
        CoroutineFailureHandler.handler("Direct")
            .handleException(EmptyCoroutineContext, IllegalArgumentException("bad arg"))
        val report = awaitReport()
        assertTrue("A direct handler call should enqueue one report", report != null)
        assertEquals(ReportKind.ERROR, report!!.kind)
        assertEquals("Direct", report.component)
        assertEquals("Coroutine failure: IllegalArgumentException", report.message)
    }

    @Test
    fun testHandlerNeverThrowsWithoutQueue() {
        // No log file, no queue: the capture path degrades to
        // log-only and must return normally, never throw.
        AdbReporter.resetForTest()
        CoroutineFailureHandler.handler("NoQueue")
            .handleException(EmptyCoroutineContext, RuntimeException("x"))
        assertEquals(0, AdbReporter.pendingReportCount())
    }
}
