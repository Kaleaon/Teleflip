// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Crash-report port (P-02/P-06, spec §5.4): the clean-shutdown
 * marker and the previous-run inspection's test guard. Split out
 * of [AdbReporterTest] the same way [AdbReporterInstallTest] was:
 * that class sits at the detekt TooManyFunctions edge.
 *
 * `setUp` mirrors [AdbReporterTest] — [AdbReporter.resetForTest]
 * leaves the after-capture trigger a no-op, so a marker report
 * enqueued here can never fire a real network send. The
 * inspection entry point itself ([AdbReporter.inspectPreviousRun])
 * needs a Context and is never called from a test; the tests
 * drive its pieces directly: [CleanShutdownMarker.check] for the
 * decision and [AdbReporter.enqueueSystemExitReport] for the
 * filing, which is exactly the marker branch the entry point
 * runs.
 */
class AdbReporterMarkerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        val testLogFile = tempFolder.newFile("test_teleflip_reports_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
        filesDir = tempFolder.newFolder("files")
    }

    @After
    fun tearDown() {
        AdbReporter.resetForTest()
    }

    @Test
    fun testNoMarkerFilesNothing() {
        val filed = CleanShutdownMarker.check(filesDir, emptyList())
        assertFalse("no marker from a previous run means no report", filed)
        assertTrue(AdbReporter.pendingReports().isEmpty())
        assertFalse(CleanShutdownMarker.file(filesDir).exists())
    }

    @Test
    fun testWriteCreatesMarker() {
        assertTrue(CleanShutdownMarker.write(filesDir))
        assertTrue(CleanShutdownMarker.file(filesDir).exists())
    }

    @Test
    fun testMarkerPresentFilesMarkerReport() {
        assertTrue(CleanShutdownMarker.write(filesDir))
        var flushCalls = 0
        AdbReporter.afterCaptureFlush = { flushCalls++ }

        val filed = CleanShutdownMarker.check(filesDir, emptyList())
        assertTrue("a marker from a previous run is an unclean exit", filed)
        AdbReporter.enqueueSystemExitReport(CleanShutdownMarker.MARKER_MESSAGE, null)

        val queued = AdbReporter.pendingReports()
        assertEquals(1, queued.size)
        val report = queued[0]
        assertEquals(ReportKind.CRASH, report.kind)
        assertEquals("SystemExit", report.component)
        assertEquals(CleanShutdownMarker.MARKER_MESSAGE, report.message)
        assertEquals(
            "the marker report keeps the title-only fingerprint, distinct from exit reports",
            CrashFingerprint.compute(ReportKind.CRASH, "SystemExit", null),
            report.fingerprint,
        )
        assertEquals("the capture trigger fires once per filed exit report", 1, flushCalls)
        // The check deleted the marker; a fresh one is written for
        // this run by the entry point, not by the check itself.
        assertFalse(CleanShutdownMarker.file(filesDir).exists())
        assertTrue(CleanShutdownMarker.write(filesDir))
        assertTrue(CleanShutdownMarker.file(filesDir).exists())
    }

    @Test
    fun testMarkerSuppressedByCoveringExitReport() {
        val markerTime = 1_700_000_000_000L
        // Write at markerTime, not just backdate the mtime: the
        // marker records startedAtMs in its body and inspect()
        // keys the suppression window off that recorded start.
        assertTrue(CleanShutdownMarker.write(filesDir, markerTime))
        assertTrue(CleanShutdownMarker.file(filesDir).setLastModified(markerTime))

        val filed = CleanShutdownMarker.check(filesDir, listOf(markerTime + 30_000L))
        assertFalse("an exit report 30 s after the marker covers the same run", filed)
        assertTrue(AdbReporter.pendingReports().isEmpty())
        assertFalse("the marker is deleted even when its report is suppressed", CleanShutdownMarker.file(filesDir).exists())
    }

    @Test
    fun testMarkerAtSuppressionBoundaryIsSuppressed() {
        val markerTime = 1_700_000_000_000L
        // Write at markerTime, not just backdate the mtime: the
        // marker records startedAtMs in its body and inspect()
        // keys the suppression window off that recorded start.
        assertTrue(CleanShutdownMarker.write(filesDir, markerTime))
        assertTrue(CleanShutdownMarker.file(filesDir).setLastModified(markerTime))

        val filed = CleanShutdownMarker.check(filesDir, listOf(markerTime + CleanShutdownMarker.SUPPRESSION_WINDOW_MS))
        assertFalse("exactly 60 s after the marker is still the same run", filed)
        assertTrue(AdbReporter.pendingReports().isEmpty())
    }

    @Test
    fun testMarkerOutsideSuppressionWindowFilesReport() {
        val markerTime = 1_700_000_000_000L
        // Write at markerTime, not just backdate the mtime: the
        // marker records startedAtMs in its body and inspect()
        // keys the suppression window off that recorded start.
        assertTrue(CleanShutdownMarker.write(filesDir, markerTime))
        assertTrue(CleanShutdownMarker.file(filesDir).setLastModified(markerTime))

        val filed = CleanShutdownMarker.check(filesDir, listOf(markerTime + CleanShutdownMarker.SUPPRESSION_WINDOW_MS + 1L))
        assertTrue("an exit report 60 s + 1 ms after the marker is a different window", filed)
    }

    @Test
    fun testRemoveDeletesMarker() {
        assertTrue(CleanShutdownMarker.write(filesDir))
        assertTrue(CleanShutdownMarker.remove(filesDir))
        assertFalse(CleanShutdownMarker.file(filesDir).exists())
        assertTrue("removing an absent marker is still clean", CleanShutdownMarker.remove(filesDir))
    }

    @Test
    fun testRecordedBackgroundStateSurfacesInFindingAndMessage() {
        val startedAt = 1_700_000_000_000L
        val backgroundAt = startedAt + 3_600_000L
        assertTrue(CleanShutdownMarker.write(filesDir, startedAt))
        assertTrue(
            CleanShutdownMarker.recordState(
                filesDir,
                CleanShutdownMarker.STATE_BACKGROUND,
                "CHAT_LIST",
                backgroundAt,
            ),
        )
        // Recording state must not move the run-start mtime the
        // suppression window keys off.
        assertEquals(startedAt, CleanShutdownMarker.file(filesDir).lastModified())

        val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
        assertTrue(finding != null && finding.reportOwed)
        assertEquals(CleanShutdownMarker.STATE_BACKGROUND, finding!!.lastState)
        assertEquals(backgroundAt, finding.lastStateAtMs)
        assertEquals("CHAT_LIST", finding.lastScreen)
        assertEquals(startedAt, finding.startedAtMs)
        val message = CleanShutdownMarker.messageFor(finding)
        assertTrue(message.startsWith(CleanShutdownMarker.MARKER_MESSAGE))
        assertTrue(message.contains("last state background"))
        assertTrue(message.contains("epochMs=$backgroundAt"))
        assertFalse(CleanShutdownMarker.file(filesDir).exists())
    }

    @Test
    fun testRecordStateNeverRecreatesRemovedMarker() {
        assertTrue(CleanShutdownMarker.write(filesDir))
        assertTrue(CleanShutdownMarker.remove(filesDir))
        assertFalse(
            CleanShutdownMarker.recordState(filesDir, CleanShutdownMarker.STATE_BACKGROUND),
        )
        assertFalse(
            "a late lifecycle callback must not resurrect a clean exit",
            CleanShutdownMarker.file(filesDir).exists(),
        )
    }

    @Test
    fun testLegacyEmptyMarkerReadsAsUnknownState() {
        // Markers written by pre-state builds are empty files.
        assertTrue(CleanShutdownMarker.file(filesDir).createNewFile())
        val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
        assertTrue(finding != null && finding.reportOwed)
        assertEquals(CleanShutdownMarker.STATE_UNKNOWN, finding!!.lastState)
        assertEquals(0L, finding.lastStateAtMs)
        assertTrue(
            CleanShutdownMarker.messageFor(finding)
                .contains("last state unknown (no timestamp recorded)"),
        )
    }

    @Test
    fun testBackgroundAndDestroyedEndingsFileAsErrorNotCrash() {
        // Dec 29, 2026: background reclaim / normal-exit endings
        // are expected on Android Go and must not file as CRASH.
        for (state in listOf(CleanShutdownMarker.STATE_BACKGROUND, CleanShutdownMarker.STATE_ACTIVITY_DESTROYED)) {
            assertTrue(CleanShutdownMarker.write(filesDir))
            assertTrue(CleanShutdownMarker.recordState(filesDir, state, "CHAT_LIST"))
            val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
            assertTrue(finding != null && finding.reportOwed)
            assertEquals(state, ReportKind.ERROR, CleanShutdownMarker.reportKindFor(finding!!))
        }
        // And the downgraded kind is what actually queues.
        AdbReporter.enqueueSystemExitReport(CleanShutdownMarker.MARKER_MESSAGE, null, ReportKind.ERROR)
        val queued = AdbReporter.pendingReports()
        assertEquals(1, queued.size)
        assertEquals(ReportKind.ERROR, queued[0].kind)
        assertEquals("SystemExit", queued[0].component)
    }

    @Test
    fun testForegroundStartedAndUnknownEndingsStayCrash() {
        for (state in listOf(
            CleanShutdownMarker.STATE_FOREGROUND,
            CleanShutdownMarker.STATE_STARTED,
            CleanShutdownMarker.STATE_UNKNOWN,
        )) {
            val finding = CleanShutdownMarker.Finding(true, state, 0L, null, 0L)
            assertEquals(state, ReportKind.CRASH, CleanShutdownMarker.reportKindFor(finding))
        }
    }

    @Test
    fun testInspectionDisabledAfterReset() {
        assertFalse(
            "after resetForTest the inspection entry point must stay off even with a queue attached",
            AdbReporter.inspectionArmed(),
        )
    }

    @Test
    fun testTeleFlipAppInspectsBeforeTelegramManager() {
        val file = repoFile("app/src/main/java/com/teleflip/app/TeleFlipApp.kt")
        val source = file.readText()
        val initAt = source.indexOf("AdbReporter.init(this)")
        assertTrue("TeleFlipApp must call AdbReporter.init", initAt >= 0)
        val inspectAt = source.indexOf("AdbReporter.inspectPreviousRun(this)")
        assertTrue("TeleFlipApp must inspect the previous run", inspectAt >= 0)
        assertTrue("inspection must run after init", initAt < inspectAt)
        val managerAt = source.indexOf("TelegramManager.getInstance")
        assertTrue("TeleFlipApp must start TelegramManager", managerAt >= 0)
        assertTrue("inspection must run before TelegramManager starts", inspectAt < managerAt)
    }

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Same candidates as AdbReporterInstallTest: run from the
        // repo root (run-one-suite.sh), from the Gradle module dir
        // (CI), or from the teleflip-webview-mcp root (pure suite).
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
