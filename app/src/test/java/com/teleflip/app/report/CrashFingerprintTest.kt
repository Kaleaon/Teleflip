// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashFingerprintTest {
    private val stackTrace: String =
        "java.lang.IllegalStateException: Crash for queue\n" +
            "\tat com.teleflip.app.MainActivity.onCreate(MainActivity.kt:123)\n" +
            "\tat android.app.Activity.performCreate(Activity.java:800)\n" +
            "\tat android.app.Instrumentation.callActivityOnCreate(Instrumentation.java:1300)"

    @Test
    fun testFingerprintIs24HexChars() {
        val fingerprint = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace)
        assertEquals(CrashFingerprint.LENGTH, fingerprint.length)
        assertTrue(fingerprint.matches(Regex("[0-9a-f]{24}")))
    }

    @Test
    fun testSameCrashSameFingerprint() {
        val first = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace)
        val second = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace)
        assertEquals(first, second)
    }

    @Test
    fun testDifferentTopFrameDifferentFingerprint() {
        val otherTrace = stackTrace.replace("MainActivity.onCreate", "ChatActivity.onResume")
        assertNotEquals(
            CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace),
            CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", otherTrace),
        )
    }

    @Test
    fun testDifferentKindDifferentFingerprint() {
        assertNotEquals(
            CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace),
            CrashFingerprint.compute(ReportKind.ERROR, "MainActivity", stackTrace),
        )
    }

    @Test
    fun testSameStackSameFingerprintAcrossComponents() {
        // The seed (spec §5.5) is kind + exception class + top
        // frames; the component only enters via the title fallback
        // when there is no stack trace. The same crash site
        // captured under a different component label is the same
        // crash, so it dedups to one queue line (spec step 3).
        assertEquals(
            CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", stackTrace),
            CrashFingerprint.compute(ReportKind.CRASH, "ChatList", stackTrace),
        )
    }

    @Test
    fun testNoStackTraceFallsBackToTitle() {
        val noTrace = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", null)
        val blankTrace = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", "")
        val whitespaceTrace = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", "   \n  ")
        assertEquals(noTrace, blankTrace)
        assertEquals(noTrace, whitespaceTrace)
        assertEquals(CrashFingerprint.LENGTH, noTrace.length)
    }

    @Test
    fun testFramelessTraceFallsBackToTitleForFrames() {
        // A trace with an exception line but no "at " frames uses
        // the title for the frames segment — stable, and different
        // from the no-trace fingerprint only via the class segment.
        val frameless = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", "java.lang.RuntimeException: boom")
        val noTrace = CrashFingerprint.compute(ReportKind.CRASH, "MainActivity", null)
        assertEquals(CrashFingerprint.LENGTH, frameless.length)
        assertNotEquals(noTrace, frameless)
    }
}
