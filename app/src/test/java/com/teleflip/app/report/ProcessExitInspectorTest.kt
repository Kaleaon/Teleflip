// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Crash-report port (P-02, spec §5.4): the pure exit decision —
 * which previous-run exit records become CRASH reports. The
 * Android-coupled query (ActivityManager) and watermark live in
 * [AdbReporter]; these tests drive [ProcessExitInspector.decide]
 * over synthetic record lists.
 */
class ProcessExitInspectorTest {
    private fun record(
        timestampMs: Long,
        reason: ProcessExitInspector.ExitReason,
        status: Int = 0,
        processName: String = "com.teleflip.app",
        description: String? = null,
    ): ProcessExitInspector.HistoricalExitRecord =
        ProcessExitInspector.HistoricalExitRecord(
            timestampMs = timestampMs,
            reason = reason,
            status = status,
            processName = processName,
            description = description,
        )

    @Test
    fun testAllFourInterestingReasonsFileReports() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(
                    record(1000L, ProcessExitInspector.ExitReason.CRASH),
                    record(2000L, ProcessExitInspector.ExitReason.CRASH_NATIVE, status = 11),
                    record(3000L, ProcessExitInspector.ExitReason.ANR),
                    record(4000L, ProcessExitInspector.ExitReason.LOW_MEMORY),
                ),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertEquals(4, decisions.size)
        assertEquals("Crash", decisions[0].message)
        assertEquals("Native Crash (SIG11)", decisions[1].message)
        assertEquals("Application Not Responding (ANR)", decisions[2].message)
        assertEquals("Low Memory Kill (LMK)", decisions[3].message)
        assertEquals(listOf(1000L, 2000L, 3000L, 4000L), decisions.map { it.timestampMs })
    }

    @Test
    fun testUninterestingReasonsFileNothing() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(
                    record(1000L, ProcessExitInspector.ExitReason.OTHER),
                    record(2000L, ProcessExitInspector.ExitReason.OTHER),
                ),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertTrue(decisions.isEmpty())
    }

    @Test
    fun testWatermarkSkipsOldRecords() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(
                    record(1000L, ProcessExitInspector.ExitReason.ANR),
                    record(2000L, ProcessExitInspector.ExitReason.ANR),
                    record(3000L, ProcessExitInspector.ExitReason.ANR),
                ),
                lastWatermarkMs = 2000L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertEquals(listOf(3000L), decisions.map { it.timestampMs })
    }

    @Test
    fun testJvmCrashWithin15sIsSkipped() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(record(100_000L, ProcessExitInspector.ExitReason.CRASH)),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = listOf(100_000L),
            )
        assertTrue("a JVM crash the handler already captured must not double-file", decisions.isEmpty())
    }

    @Test
    fun testJvmCrashAtExactly15sIsSkipped() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(record(100_000L, ProcessExitInspector.ExitReason.CRASH)),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = listOf(115_000L),
            )
        assertTrue(decisions.isEmpty())
    }

    @Test
    fun testJvmCrashOutside15sIsKept() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(record(100_000L, ProcessExitInspector.ExitReason.CRASH)),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = listOf(115_001L),
            )
        assertEquals(1, decisions.size)
    }

    @Test
    fun testNativeCrashWithin15sIsNotSkipped() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(record(100_000L, ProcessExitInspector.ExitReason.CRASH_NATIVE, status = 6)),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = listOf(100_000L),
            )
        assertEquals("the 15 s skip is for JVM crashes only — a native crash is never handler-captured", 1, decisions.size)
    }

    @Test
    fun testEmptyListFilesNothing() {
        val decisions =
            ProcessExitInspector.decide(
                emptyList(),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertTrue(decisions.isEmpty())
    }

    @Test
    fun testMessagesDifferPerReason() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(
                    record(1000L, ProcessExitInspector.ExitReason.CRASH),
                    record(2000L, ProcessExitInspector.ExitReason.CRASH_NATIVE, status = 11),
                    record(3000L, ProcessExitInspector.ExitReason.ANR),
                    record(4000L, ProcessExitInspector.ExitReason.LOW_MEMORY),
                ),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertEquals(4, decisions.map { it.message }.toSet().size)
        assertEquals(4, decisions.map { it.stackTrace }.toSet().size)
    }

    @Test
    fun testStackTraceCarriesLabelProcessAndDescription() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(
                    record(
                        1000L,
                        ProcessExitInspector.ExitReason.CRASH_NATIVE,
                        status = 11,
                        description = "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)",
                    ),
                ),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertEquals(1, decisions.size)
        assertEquals(
            "Native Crash (SIG11) in com.teleflip.app\nsignal 11 (SIGSEGV), code 1 (SEGV_MAPERR)",
            decisions[0].stackTrace,
        )
    }

    @Test
    fun testStackTraceWithoutDescriptionIsLabelAndProcess() {
        val decisions =
            ProcessExitInspector.decide(
                listOf(record(1000L, ProcessExitInspector.ExitReason.ANR)),
                lastWatermarkMs = 0L,
                recentJvmCrashEpochs = emptyList(),
            )
        assertEquals(1, decisions.size)
        assertEquals("Application Not Responding (ANR) in com.teleflip.app", decisions[0].stackTrace)
    }
}
