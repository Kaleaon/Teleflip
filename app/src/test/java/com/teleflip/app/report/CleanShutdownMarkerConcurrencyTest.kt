// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Concurrency, flush-isolation, deduplication, and atomic-write
 * regression tests for [CleanShutdownMarker]'s dedicated
 * `CleanShutdownMarker-IO` executor and `markerLock`.
 */
class CleanShutdownMarkerConcurrencyTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File

    @Before
    fun setUp() {
        AdbReporter.resetForTest()
        val testLogFile = tempFolder.newFile("test_marker_concurrency_${System.currentTimeMillis()}.log")
        AdbReporter.setLogFile(testLogFile)
        filesDir = tempFolder.newFolder("files")
    }

    @After
    fun tearDown() {
        AdbReporter.resetForTest()
    }

    @Test
    fun testRemoveAsyncCompletesPromptlyWhileAdbReporterWorkerIsBlocked() {
        assertTrue(CleanShutdownMarker.write(filesDir, 1_700_000_000_000L))
        // Warm up the dedicated marker executor before timing so thread
        // creation jitter does not affect the 100 ms isolation budget.
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST")
        CleanShutdownMarker.awaitIoForTest()

        val workerBlocked = CountDownLatch(1)
        val releaseWorker = CountDownLatch(1)
        AdbReporter.afterCaptureFlush = {
            workerBlocked.countDown()
            releaseWorker.await(5, TimeUnit.SECONDS)
        }

        try {
            AdbReporter.reportError("FlushIsolationTest", "simulate slow HTTP flush")
            assertTrue(
                "AdbReporter-Worker should be blocked in afterCaptureFlush",
                workerBlocked.await(2, TimeUnit.SECONDS),
            )

            val startNs = System.nanoTime()
            CleanShutdownMarker.removeAsync(filesDir)
            CleanShutdownMarker.awaitIoForTest(timeoutMs = 1_000L)
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)

            assertFalse(
                "clean_shutdown must be deleted while AdbReporter-Worker is still blocked",
                CleanShutdownMarker.file(filesDir).exists(),
            )
            assertEquals(
                "AdbReporter-Worker must still be blocked during marker removal",
                1L,
                releaseWorker.count,
            )
            assertTrue(
                "removeAsync should complete within 100 ms on CleanShutdownMarker-IO, took ${elapsedMs}ms",
                elapsedMs <= 100L,
            )
        } finally {
            releaseWorker.countDown()
            AdbReporter.awaitWorkerForTest()
        }
    }

    @Test
    fun testStartupGatePreservesPreviousFindingAndAppliesForegroundAfterWrite() {
        val prevStartedAt = 1_700_000_000_000L
        val prevBgAt = prevStartedAt + 60_000L
        val newStartedAt = 1_700_001_000_000L
        val fgAt1 = newStartedAt + 100L
        val fgAt2 = newStartedAt + 250L

        assertTrue(CleanShutdownMarker.write(filesDir, prevStartedAt))
        assertTrue(
            CleanShutdownMarker.recordState(
                filesDir,
                CleanShutdownMarker.STATE_BACKGROUND,
                "CONVERSATION",
                prevBgAt,
            ),
        )

        val token = CleanShutdownMarker.beginStartupInspection()
        // Simulate MainActivity.onStart + onResume firing before
        // AdbReporter-Worker finishes startup inspection.
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", fgAt1)
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", fgAt2)

        val findingRef = AtomicReference<CleanShutdownMarker.Finding?>()
        val workerDone = CountDownLatch(1)
        Thread {
            try {
                findingRef.set(
                    CleanShutdownMarker.completeStartupInspection(
                        filesDir,
                        emptyList(),
                        token,
                        newStartedAt,
                    ),
                )
            } finally {
                workerDone.countDown()
            }
        }.start()

        assertTrue(workerDone.await(5, TimeUnit.SECONDS))
        CleanShutdownMarker.awaitIoForTest()

        val previousFinding = findingRef.get()
        assertNotNull("previous run finding must not be lost", previousFinding)
        assertTrue(previousFinding!!.reportOwed)
        assertEquals(CleanShutdownMarker.STATE_BACKGROUND, previousFinding.lastState)
        assertEquals(prevBgAt, previousFinding.lastStateAtMs)
        assertEquals("CONVERSATION", previousFinding.lastScreen)
        assertEquals(prevStartedAt, previousFinding.startedAtMs)

        val markerFile = CleanShutdownMarker.file(filesDir)
        assertTrue("fresh marker must exist after startup", markerFile.exists())
        assertEquals(newStartedAt, markerFile.lastModified())
        assertNoTempFiles(filesDir)

        val currentFinding = CleanShutdownMarker.inspect(filesDir, emptyList())
        assertNotNull(currentFinding)
        assertEquals(
            "marker must reflect STATE_FOREGROUND and never revert to STATE_STARTED",
            CleanShutdownMarker.STATE_FOREGROUND,
            currentFinding!!.lastState,
        )
        assertEquals("CHAT_LIST", currentFinding.lastScreen)
        assertEquals("duplicate onResume transition must be deduplicated", fgAt1, currentFinding.lastStateAtMs)
        assertEquals(newStartedAt, currentFinding.startedAtMs)
    }

    @Test
    fun testDeduplicationPreservesMtimeAndLeavesNoTempFiles() {
        val startedAt = 1_700_000_000_000L
        val t1 = startedAt + 1_000L
        val t2 = startedAt + 2_000L
        val t3 = startedAt + 3_000L
        val t4 = startedAt + 4_000L

        assertTrue(CleanShutdownMarker.write(filesDir, startedAt))
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", t1)
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", t2)
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", t3)
        CleanShutdownMarker.awaitIoForTest()

        assertEquals(startedAt, CleanShutdownMarker.file(filesDir).lastModified())
        assertNoTempFiles(filesDir)

        // Switching screen must trigger a new write.
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CONVERSATION", t4)
        CleanShutdownMarker.awaitIoForTest()

        assertEquals(startedAt, CleanShutdownMarker.file(filesDir).lastModified())
        assertNoTempFiles(filesDir)

        val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
        assertNotNull(finding)
        assertEquals(CleanShutdownMarker.STATE_FOREGROUND, finding!!.lastState)
        assertEquals("CONVERSATION", finding.lastScreen)
        assertEquals(t4, finding.lastStateAtMs)
        assertEquals(startedAt, finding.startedAtMs)
    }

    @Test
    fun testRecordStateAsyncNeverRecreatesRemovedMarker() {
        assertTrue(CleanShutdownMarker.write(filesDir, 1_700_000_000_000L))
        CleanShutdownMarker.removeAsync(filesDir)
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_BACKGROUND, "CHAT_LIST")
        CleanShutdownMarker.awaitIoForTest()

        assertFalse(
            "recordStateAsync must never resurrect a marker deleted by removeAsync",
            CleanShutdownMarker.file(filesDir).exists(),
        )
        assertNoTempFiles(filesDir)
    }

    @Test
    fun testCancelStartupInspectionDrainsBufferedUpdates() {
        val startedAt = 1_700_000_000_000L
        val fgAt = startedAt + 500L
        assertTrue(CleanShutdownMarker.write(filesDir, startedAt))

        val token = CleanShutdownMarker.beginStartupInspection()
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "SETTINGS", fgAt)
        CleanShutdownMarker.cancelStartupInspectionIfPending(token)
        CleanShutdownMarker.awaitIoForTest()

        val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
        assertNotNull(finding)
        assertEquals(CleanShutdownMarker.STATE_FOREGROUND, finding!!.lastState)
        assertEquals("SETTINGS", finding.lastScreen)
        assertEquals(fgAt, finding.lastStateAtMs)
    }

    @Test
    fun testParallelStressInspectWriteRecordStateAsyncAndRemoveAsync() {
        val errors = CopyOnWriteArrayList<Throwable>()
        val startGate = CountDownLatch(1)
        val iterations = 80
        val validStates =
            setOf(
                CleanShutdownMarker.STATE_STARTED,
                CleanShutdownMarker.STATE_FOREGROUND,
                CleanShutdownMarker.STATE_BACKGROUND,
                CleanShutdownMarker.STATE_ACTIVITY_DESTROYED,
            )

        val threads =
            listOf(
                Thread {
                    runStressWorker(startGate, errors, iterations) { i ->
                        CleanShutdownMarker.write(filesDir, 1_700_000_000_000L + i * 1_000L)
                    }
                },
                Thread {
                    runStressWorker(startGate, errors, iterations) { i ->
                        val state =
                            if (i % 2 == 0) {
                                CleanShutdownMarker.STATE_FOREGROUND
                            } else {
                                CleanShutdownMarker.STATE_BACKGROUND
                            }
                        val screen = if (i % 3 == 0) "CHAT_LIST" else "CONVERSATION"
                        CleanShutdownMarker.recordStateAsync(filesDir, state, screen, 1_700_000_000_000L + i)
                    }
                },
                Thread {
                    runStressWorker(startGate, errors, iterations) {
                        val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
                        if (finding != null) {
                            assertTrue("unexpected state ${finding.lastState}", finding.lastState in validStates)
                        }
                    }
                },
                Thread {
                    runStressWorker(startGate, errors, iterations) {
                        CleanShutdownMarker.removeAsync(filesDir)
                    }
                },
            )

        threads.forEach { it.start() }
        startGate.countDown()
        threads.forEach { it.join(10_000L) }
        CleanShutdownMarker.awaitIoForTest()

        assertTrue("parallel marker stress test threw: $errors", errors.isEmpty())
        assertNoTempFiles(filesDir)
        if (CleanShutdownMarker.file(filesDir).exists()) {
            val finding = CleanShutdownMarker.inspect(filesDir, emptyList())
            assertNotNull(finding)
            assertTrue("final state must be valid: ${finding!!.lastState}", finding.lastState in validStates)
        }
    }

    @Test
    fun testHundredSimulatedLifecycleTransitionsReturnPromptlyOnCallingThread() {
        val startedAt = 1_700_000_000_000L
        assertTrue(CleanShutdownMarker.write(filesDir, startedAt))
        // Warm executor once.
        CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, "CHAT_LIST", startedAt)
        CleanShutdownMarker.awaitIoForTest()

        val startNs = System.nanoTime()
        for (i in 0 until 100) {
            val screen = if (i % 2 == 0) "CHAT_LIST" else "CONVERSATION"
            CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, screen, startedAt + i)
            CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_FOREGROUND, screen, startedAt + i + 1)
            CleanShutdownMarker.recordStateAsync(filesDir, CleanShutdownMarker.STATE_BACKGROUND, screen, startedAt + i + 2)
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
        CleanShutdownMarker.awaitIoForTest()

        assertTrue("100 async lifecycle transitions should not block caller, took ${elapsedMs}ms", elapsedMs < 200L)
        assertNoTempFiles(filesDir)
    }

    private fun runStressWorker(
        startGate: CountDownLatch,
        errors: CopyOnWriteArrayList<Throwable>,
        iterations: Int,
        action: (Int) -> Unit,
    ) {
        try {
            startGate.await(5, TimeUnit.SECONDS)
            for (i in 0 until iterations) {
                action(i)
            }
        } catch (t: Throwable) {
            errors.add(t)
        }
    }

    private fun assertNoTempFiles(dir: File) {
        val tmpFiles = dir.listFiles { _, name -> name.endsWith(".tmp") }?.toList().orEmpty()
        assertTrue("no .tmp marker files should remain, found $tmpFiles", tmpFiles.isEmpty())
    }
}
