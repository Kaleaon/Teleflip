// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * Robolectric tests for [ReportMailSender]. The sender reads real
 * [Intent] state (action / type / extras / flags / data), so it runs
 * under Robolectric shadows: the mockable android.jar returns defaults
 * for every Intent accessor, and hand fakes subclassing [Context] or
 * [PackageManager] cannot compile against it (104 + 95 abstract
 * members). Mail-app resolution is staged through
 * [org.robolectric.shadows.ShadowPackageManager.addResolveInfoForIntent];
 * started intents are read back through
 * [org.robolectric.shadows.ShadowContextWrapper.getNextStartedActivity].
 */
@RunWith(RobolectricTestRunner::class)
class ReportMailSenderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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

    /**
     * The exact ACTION_SEND intent [ReportMailSender.sendReport]
     * builds for [report], so the staged resolve entry matches it by
     * action + type (extras are not part of intent equality).
     */
    private fun sendIntent(): Intent =
        Intent(Intent.ACTION_SEND).apply {
            setType("message/rfc822")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(BugReportEmail.RECIPIENT))
            putExtra(Intent.EXTRA_SUBJECT, BugReportEmail.subjectFor(report()))
            putExtra(Intent.EXTRA_TEXT, BugReportEmail.bodyFor(report()))
        }

    /** The exact ACTION_SENDTO fallback intent the sender builds. */
    private fun mailtoIntent(): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse(BugReportEmail.mailtoUri(report())))

    /** The mailto probe [ReportMailSender.hasMailApp] resolves. */
    private fun probeIntent(): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BugReportEmail.RECIPIENT}"))

    /** Stage mail-app resolution for the given intents on this app's PM. */
    private fun resolve(vararg intents: Intent) {
        val pm = shadowOf(context.packageManager)
        intents.forEach { pm.addResolveInfoForIntent(it, ResolveInfo()) }
    }

    private fun startedIntent(): Intent? {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return shadowOf(app).nextStartedActivity
    }

    @Test
    fun testHasMailAppTrueWhenSendtoResolves() {
        resolve(probeIntent())
        assertTrue(ReportMailSender.hasMailApp(context))
    }

    @Test
    fun testHasMailAppFalseWhenNothingResolves() {
        assertFalse(ReportMailSender.hasMailApp(context))
    }

    @Test
    fun testSendReportOpensMailComposerWithFullBody() {
        resolve(sendIntent())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val started = startedIntent()
        assertEquals(Intent.ACTION_SEND, started?.action)
        assertEquals("message/rfc822", started?.type)
        assertEquals(arrayOf("tinker-ai@muse.ai").toList(), started?.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
        val subject = started?.getStringExtra(Intent.EXTRA_SUBJECT)
        assertTrue(subject?.startsWith("[Bug Report] TeleFlip 1.1.1 Android ERROR: MainActivity") == true)
        assertTrue(started?.getStringExtra(Intent.EXTRA_TEXT)?.contains("TeleFlip bug report") == true)
    }

    @Test
    fun testSendReportFromNonActivityAddsNewTaskFlag() {
        resolve(sendIntent())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val flags = startedIntent()?.flags ?: 0
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun testSendReportFromActivityAddsNoNewTaskFlag() {
        resolve(sendIntent())
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertTrue(ReportMailSender.sendReport(activity, report()))
        val started = shadowOf(activity).nextStartedActivity
        val flags = started?.flags ?: 0
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0)
    }

    @Test
    fun testSendReportFallsBackToMailto() {
        resolve(mailtoIntent())
        assertTrue(ReportMailSender.sendReport(context, report()))
        val started = startedIntent()
        assertEquals(Intent.ACTION_SENDTO, started?.action)
        assertTrue(started?.data?.toString()?.startsWith("mailto:tinker-ai@muse.ai?subject=") == true)
    }

    @Test
    fun testSendReportNoMailAppReturnsFalse() {
        assertFalse(ReportMailSender.sendReport(context, report()))
        assertNull(startedIntent())
    }

    @Test
    fun testSendReportStartThrowsReturnsFalse() {
        resolve(sendIntent())
        val throwing = mock(Context::class.java)
        `when`(throwing.packageManager).thenReturn(context.packageManager)
        doAnswer { throw RuntimeException("no activity to handle intent") }.`when`(throwing).startActivity(any(Intent::class.java))
        assertFalse(ReportMailSender.sendReport(throwing, report()))
    }

    @Test
    fun testSendOldestPendingEmptyQueueReturnsNull() {
        val queue = ReportQueue(tempFolder.newFolder("empty-${System.nanoTime()}"))
        assertNull(ReportMailSender.sendOldestPending(context, queue))
        assertNull(startedIntent())
    }

    @Test
    fun testSendOldestPendingSendsOldestAndKeepsQueue() {
        resolve(sendIntent())
        val queue = queueWith(report(id = "old"), report(id = "new", component = "Other"))
        val sent = ReportMailSender.sendOldestPending(context, queue)
        assertEquals("old", sent?.id)
        // The sender never removes: the report stays queued until Joe
        // confirms the mail was sent and the caller drops it.
        assertEquals(2, queue.pending().size)
    }

    @Test
    fun testSendOldestPendingNoMailAppReturnsNull() {
        val queue = queueWith(report(id = "old"))
        assertNull(ReportMailSender.sendOldestPending(context, queue))
        assertEquals(1, queue.pending().size)
    }
}
