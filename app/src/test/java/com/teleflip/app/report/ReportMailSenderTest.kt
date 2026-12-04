// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Stub-based tests for [ReportMailSender]: the `android.*` classes
 * come from minimal throwaway stubs (same pattern as the
 * AdbReporterTest standalone run), so the sender's intent building,
 * mail-app resolution, fallback, and flag handling are exercised
 * without a device or Gradle.
 */
class ReportMailSenderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakePackageManager(
        private val resolveSend: Boolean = true,
        private val resolveSendto: Boolean = true,
    ) : PackageManager() {
        override fun resolveActivity(
            intent: Intent,
            flags: Int,
        ): ResolveInfo? =
            when (intent.getAction()) {
                Intent.ACTION_SEND -> if (resolveSend) ResolveInfo() else null
                Intent.ACTION_SENDTO -> if (resolveSendto) ResolveInfo() else null
                else -> null
            }
    }

    private open class FakeContext(
        private val pm: PackageManager,
        var throwOnStart: Boolean = false,
    ) : Context() {
        var started: Intent? = null

        override fun getPackageManager(): PackageManager = pm

        override fun startActivity(intent: Intent) {
            if (throwOnStart) throw RuntimeException("no activity to handle intent")
            started = intent
        }
    }

    private class FakeActivity(
        pm: PackageManager,
    ) : Activity() {
        private val fakePm: PackageManager = pm
        var started: Intent? = null

        override fun getPackageManager(): PackageManager = fakePm

        override fun startActivity(intent: Intent) {
            started = intent
        }
    }

    private fun report(
        id: String = "r1",
        component: String = "MainActivity",
    ): BugReport =
        BugReport(
            id = id,
            epochMs = 1_700_000_000_000L,
            kind = ReportKind.ERROR,
            component = component,
            message = "boom",
            stackTrace = null,
            logTail = emptyList(),
            appVersion = "1.1.1",
            appVersionCode = 12,
            deviceModel = "Test",
            deviceApi = 27,
        )

    private fun queueWith(vararg reports: BugReport): ReportQueue {
        val dir: File = tempFolder.newFolder("queue-${System.nanoTime()}")
        val queue = ReportQueue(dir)
        reports.forEach { queue.enqueue(it) }
        return queue
    }

    @Test
    fun testHasMailAppTrueWhenSendtoResolves() {
        val context = FakeContext(FakePackageManager(resolveSend = false, resolveSendto = true))
        assertTrue(ReportMailSender.hasMailApp(context))
    }

    @Test
    fun testHasMailAppFalseWhenNothingResolves() {
        val context = FakeContext(FakePackageManager(resolveSend = false, resolveSendto = false))
        assertFalse(ReportMailSender.hasMailApp(context))
    }

    @Test
    fun testSendReportOpensMailComposerWithFullBody() {
        val context = FakeContext(FakePackageManager())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val started = context.started
        assertEquals(Intent.ACTION_SEND, started?.getAction())
        assertEquals("message/rfc822", started?.getType())
        assertEquals(arrayOf("tinker-ai@muse.ai").toList(), started?.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
        val subject = started?.getStringExtra(Intent.EXTRA_SUBJECT)
        assertTrue(subject?.startsWith("[Bug Report] TeleFlip 1.1.1 Android ERROR: MainActivity") == true)
        assertTrue(started?.getStringExtra(Intent.EXTRA_TEXT)?.contains("TeleFlip bug report") == true)
    }

    @Test
    fun testSendReportFromNonActivityAddsNewTaskFlag() {
        val context = FakeContext(FakePackageManager())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val flags = context.started?.getFlags() ?: 0
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun testSendReportFromActivityAddsNoNewTaskFlag() {
        val context = FakeActivity(FakePackageManager())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val flags = context.started?.getFlags() ?: 0
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0)
    }

    @Test
    fun testSendReportFallsBackToMailto() {
        val context = FakeContext(FakePackageManager(resolveSend = false, resolveSendto = true))
        assertTrue(ReportMailSender.sendReport(context, report()))
        val started = context.started
        assertEquals(Intent.ACTION_SENDTO, started?.getAction())
        assertTrue(started?.getData()?.toString()?.startsWith("mailto:tinker-ai@muse.ai?subject=") == true)
    }

    @Test
    fun testSendReportNoMailAppReturnsFalse() {
        val context = FakeContext(FakePackageManager(resolveSend = false, resolveSendto = false))
        assertFalse(ReportMailSender.sendReport(context, report()))
        assertNull(context.started)
    }

    @Test
    fun testSendReportStartThrowsReturnsFalse() {
        val context = FakeContext(FakePackageManager(), throwOnStart = true)
        assertFalse(ReportMailSender.sendReport(context, report()))
    }

    @Test
    fun testSendOldestPendingEmptyQueueReturnsNull() {
        val context = FakeContext(FakePackageManager())
        val queue = ReportQueue(tempFolder.newFolder("empty-${System.nanoTime()}"))
        assertNull(ReportMailSender.sendOldestPending(context, queue))
        assertNull(context.started)
    }

    @Test
    fun testSendOldestPendingSendsOldestAndKeepsQueue() {
        val context = FakeContext(FakePackageManager())
        val queue = queueWith(report(id = "old"), report(id = "new", component = "Other"))
        val sent = ReportMailSender.sendOldestPending(context, queue)
        assertEquals("old", sent?.id)
        // The sender never removes: the report stays queued until Joe
        // confirms the mail was sent and the caller drops it.
        assertEquals(2, queue.pending().size)
    }

    @Test
    fun testSendOldestPendingNoMailAppReturnsNull() {
        val context = FakeContext(FakePackageManager(resolveSend = false, resolveSendto = false))
        val queue = queueWith(report(id = "old"))
        assertNull(ReportMailSender.sendOldestPending(context, queue))
        assertEquals(1, queue.pending().size)
    }
}
