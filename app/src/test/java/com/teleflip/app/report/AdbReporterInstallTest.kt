// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Crash-report port (P-01): the uncaught handler installs in
 * TeleFlipApp.onCreate and exactly once — the MainActivity init is
 * a harmless second call. Split out of [AdbReporterTest] the same
 * way [AdbReporterAfterCaptureFlushTest] was: that class sits at
 * the detekt TooManyFunctions edge.
 *
 * The handler is JVM-wide, so each test saves the previous default
 * handler and restores it in [tearDown]; [AdbReporter.resetForTest]
 * also restores it. A crash on a worker thread must land a CRASH
 * report in the queue without firing a real flush — setUp mirrors
 * [AdbReporterTest], so the after-capture trigger stays a no-op.
 */
class AdbReporterInstallTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private var savedHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        val testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
        savedHandler = Thread.getDefaultUncaughtExceptionHandler()
    }

    @After
    fun tearDown() {
        AdbReporter.resetForTest()
        Thread.setDefaultUncaughtExceptionHandler(savedHandler)
    }

    @Test
    fun testInstallTwiceKeepsOneHandler() {
        AdbReporter.installUncaughtHandler()
        val first = Thread.getDefaultUncaughtExceptionHandler()
        assertNotNull("install must set a default handler", first)

        AdbReporter.installUncaughtHandler()
        val second = Thread.getDefaultUncaughtExceptionHandler()
        assertSame("second install must not re-wrap the handler", first, second)
    }

    @Test
    fun testWorkerThreadCrashLandsCrashReport() {
        AdbReporter.installUncaughtHandler()
        val thread =
            Thread {
                throw RuntimeException("Install test crash")
            }.apply { name = "InstallTestWorker" }
        thread.start()
        thread.join()

        val queued = AdbReporter.pendingReports()
        assertEquals(1, queued.size)
        val report = queued[0]
        assertEquals(ReportKind.CRASH, report.kind)
        assertEquals("Thread: InstallTestWorker", report.component)
        assertEquals("Install test crash", report.message)
        assertTrue(report.stackTrace?.contains("RuntimeException") == true)
    }

    @Test
    fun testTeleFlipAppInstallsHandlerBeforeTelegramManager() {
        val file = repoFile("app/src/main/java/com/teleflip/app/TeleFlipApp.kt")
        val source = file.readText()
        val installAt = source.indexOf("AdbReporter.init(this)")
        assertTrue("TeleFlipApp must call AdbReporter.init", installAt >= 0)
        val managerAt = source.indexOf("TelegramManager.getInstance")
        assertTrue("TeleFlipApp must start TelegramManager", managerAt >= 0)
        assertTrue("handler install must come before TelegramManager starts", installAt < managerAt)
        val serviceAt = source.indexOf("TeleFlipNotificationService.startOrStop")
        assertTrue("TeleFlipApp must start the notification service", serviceAt >= 0)
        assertTrue("handler install must come before the notification service starts", installAt < serviceAt)
    }

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Same candidates as TextSizeDriftTest: run from the repo
        // root (run-one-suite.sh), from the Gradle module dir (CI),
        // or from the teleflip-webview-mcp root (pure suite).
        val tried =
            listOf(
                File(relative),
                File("../$relative"),
                File("scratch/robo4151/$relative"),
                File("scratch/chatphoto/teleflip/$relative"),
                File("worktree/teleflip/$relative"),
            )
        for (file in tried) {
            if (file.exists()) return file
        }
        throw AssertionError(
            "Could not find $relative (tried ${tried.joinToString { it.path }})",
        )
    }
}
