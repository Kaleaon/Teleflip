// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class BugReportEmailTest {
    private fun sample(): BugReport =
        BugReport(
            id = "r1",
            epochMs = 1764834000000L,
            kind = ReportKind.CRASH,
            component = "ChatList",
            message = "boom",
            stackTrace = "java.lang.RuntimeException: boom\n\tat ChatList.load(ChatList.kt:42)",
            logTail = listOf("[2026-12-04 05:10:00.000] [ERROR] [Chat] boom"),
            appVersion = "1.1.0",
            appVersionCode = 11,
            deviceModel = "SC3218",
            deviceApi = 26,
        )

    @Test
    fun testSubjectFormat() {
        assertEquals(
            "[Bug Report] TeleFlip 1.1.0 Android CRASH: ChatList",
            BugReportEmail.subjectFor(sample()),
        )
    }

    @Test
    fun testRecipientIsTinkerMail() {
        assertEquals("tinker-ai@muse.ai", BugReportEmail.RECIPIENT)
    }

    @Test
    fun testBodyContainsHeaderContextAndJson() {
        val body = BugReportEmail.bodyFor(sample())
        assertTrue(body.contains("TeleFlip bug report"))
        assertTrue(body.contains("App: TeleFlip 1.1.0 (11)"))
        assertTrue(body.contains("Device: SC3218, Android API 26"))
        assertTrue(body.contains("Kind: CRASH"))
        assertTrue(body.contains("Component: ChatList"))
        assertTrue(body.contains("Message: boom"))
        assertTrue(body.contains("java.lang.RuntimeException: boom"))
        assertTrue(body.contains("[2026-12-04 05:10:00.000] [ERROR] [Chat] boom"))
        assertTrue(body.contains("--- Report JSON ---"))
        assertTrue(body.contains("\"schema\":1"))
        assertTrue(body.contains("\"id\":\"r1\""))
    }

    @Test
    fun testBodyRedactsSecrets() {
        val leaky =
            sample().copy(
                component = "Login",
                message = "login failed api_hash=abcdef0123456789 phone +15551234567",
                stackTrace = "at Login.submit(password=hunter2)",
            )
        val body = BugReportEmail.bodyFor(leaky)
        assertFalse(body.contains("abcdef0123456789"))
        assertFalse(body.contains("+15551234567"))
        assertFalse(body.contains("hunter2"))
        assertTrue(body.contains("api_hash=***"))
        assertTrue(body.contains("phone +***"))
        assertTrue(body.contains("password=***"))
    }

    @Test
    fun testSubjectRedactsComponent() {
        val leaky = sample().copy(component = "Login phone +15551234567")
        val subject = BugReportEmail.subjectFor(leaky)
        assertFalse(subject.contains("+15551234567"))
        assertTrue(subject.contains("phone +***"))
    }

    @Test
    fun testMailtoUriRoundTrip() {
        val uri = BugReportEmail.mailtoUri(sample())
        assertTrue(uri.startsWith("mailto:tinker-ai@muse.ai?subject="))
        val query = uri.substringAfter("?")
        val params =
            query.split("&").associate {
                val parts = it.split("=", limit = 2)
                parts[0] to URLDecoder.decode(parts[1], Charsets.UTF_8.name())
            }
        assertEquals(BugReportEmail.subjectFor(sample()), params["subject"])
        assertEquals(BugReportEmail.mailtoBodyFor(sample()), params["body"])
    }

    @Test
    fun testMailtoBodyIsSummaryOnly() {
        val body = BugReportEmail.mailtoBodyFor(sample())
        assertTrue(body.contains("TeleFlip bug report"))
        assertTrue(body.contains("Message: boom"))
        assertFalse(body.contains("java.lang.RuntimeException: boom"))
        assertFalse(body.contains("[2026-12-04 05:10:00.000] [ERROR] [Chat] boom"))
        assertFalse(body.contains("--- Report JSON ---"))
    }

    @Test
    fun testMailtoBodyTruncatesLongMessage() {
        val long = sample().copy(message = "x".repeat(3000))
        val body = BugReportEmail.mailtoBodyFor(long)
        assertTrue(body.length <= BugReportEmail.MAX_MAILTO_BODY_CHARS + 100)
        assertTrue(body.contains("(truncated"))
        assertFalse(body.contains("x".repeat(3000)))
    }

    @Test
    fun testMailtoBodyShortMessageNotTruncated() {
        val body = BugReportEmail.mailtoBodyFor(sample())
        assertFalse(body.contains("(truncated"))
        assertTrue(body.length <= BugReportEmail.MAX_MAILTO_BODY_CHARS)
    }
}
