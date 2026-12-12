// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportRedactorTest {
    @Test
    fun testPlainTextUnchanged() {
        val text = "Login succeeded for chat 12345 at 2026-12-04 05:10:00"
        assertEquals(text, ReportRedactor.redact(text))
    }

    @Test
    fun testEmptyInput() {
        assertEquals("", ReportRedactor.redact(""))
    }

    @Test
    fun testApiIdAndHashRedactedKeyKept() {
        assertEquals("api_id=***", ReportRedactor.redact("api_id=123456"))
        assertEquals("api_hash=***", ReportRedactor.redact("api_hash=abcdef0123456789"))
        assertEquals("apiId: ***", ReportRedactor.redact("apiId: 123456"))
    }

    @Test
    fun testQuotedValueRedactedQuotesKept() {
        // The Linkpoint redactor missed this form first; the separator
        // pattern covers quoted values from the start here.
        assertEquals("api_key \"***\"", ReportRedactor.redact("api_key \"abcdef0123456789\""))
        assertEquals("\"password\": \"***\"", ReportRedactor.redact("\"password\": \"hunter2\""))
        assertEquals("'api_hash': '***'", ReportRedactor.redact("'api_hash': 'abcdef0123'"))
        assertEquals("token='***'", ReportRedactor.redact("token='abc123'"))
    }

    @Test
    fun testPasswordFormsRedacted() {
        assertEquals("password: ***", ReportRedactor.redact("password: hunter2"))
        assertEquals("passwd=***", ReportRedactor.redact("passwd=secret"))
        assertEquals("passcode=***", ReportRedactor.redact("passcode=1234"))
        assertEquals("pin=***", ReportRedactor.redact("pin=9876"))
    }

    @Test
    fun testTokenAndSecretRedacted() {
        assertEquals("token=***", ReportRedactor.redact("token=abc123"))
        assertEquals("csrf_token=***", ReportRedactor.redact("csrf_token=abc123"))
        assertEquals("auth_token=***", ReportRedactor.redact("auth_token=abc123"))
        assertEquals("access_token=***", ReportRedactor.redact("access_token=abc123"))
        assertEquals("secret=***", ReportRedactor.redact("secret=topsecret"))
    }

    @Test
    fun testSessionAndCodeRedacted() {
        assertEquals("session_id=***", ReportRedactor.redact("session_id=deadbeef"))
        assertEquals(
            "secure_session_id=***",
            ReportRedactor.redact("secure_session_id=deadbeef"),
        )
        assertEquals("sms_code=***", ReportRedactor.redact("sms_code=12345"))
        assertEquals(
            "verification_code=***",
            ReportRedactor.redact("verification_code=12345"),
        )
        assertEquals("otp=***", ReportRedactor.redact("otp=123456"))
    }

    @Test
    fun testAuthorizationHeaderFullyRedacted() {
        assertEquals(
            "Authorization: ***",
            ReportRedactor.redact("Authorization: Bearer abc123def456"),
        )
        assertEquals(
            "authorization: ***",
            ReportRedactor.redact("authorization: Basic dXNlcjpwYXNz"),
        )
        assertEquals("Bearer ***", ReportRedactor.redact("Bearer abc123def456"))
    }

    @Test
    fun testPhoneNumberRedacted() {
        assertEquals("call +*** now", ReportRedactor.redact("call +15551234567 now"))
        assertEquals("phone_number=***", ReportRedactor.redact("phone_number=+15551234567"))
        assertEquals("phone: ***", ReportRedactor.redact("phone: +442071234567"))
    }

    @Test
    fun testCaseInsensitiveKeys() {
        assertEquals("PASSWORD=***", ReportRedactor.redact("PASSWORD=hunter2"))
        assertEquals("Api_Hash=***", ReportRedactor.redact("Api_Hash=abcdef"))
    }

    @Test
    fun testNonSensitiveKeysUntouched() {
        val text = "username=joe chat_id=12345 version=1.1.0 count=42"
        assertEquals(text, ReportRedactor.redact(text))
    }

    @Test
    fun testOrdinaryWordsNotRedacted() {
        // `pin` inside another word, and a bare `token` mention with
        // no value, must not eat surrounding text.
        assertEquals("shipping: fast", ReportRedactor.redact("shipping: fast"))
        assertEquals("token expired", ReportRedactor.redact("token expired"))
        assertEquals("mapping: a->b", ReportRedactor.redact("mapping: a->b"))
    }

    @Test
    fun testBareNumbersAndHexUntouched() {
        val text = "commit deadbeef0123456789abcdef chat 1234567890 took 42ms"
        assertEquals(text, ReportRedactor.redact(text))
    }

    @Test
    fun testMultiLineStackTraceOnlySecretRedacted() {
        val trace =
            "java.lang.RuntimeException: login failed\n" +
                "\tat com.teleflip.app.Login.submit(api_hash=abcdef0123)\n" +
                "\tat com.teleflip.app.MainActivity.onCreate(MainActivity.kt:123)"
        val redacted = ReportRedactor.redact(trace)
        assertTrue(redacted.contains("api_hash=***"))
        assertTrue(!redacted.contains("abcdef0123"))
        assertTrue(redacted.contains("MainActivity.kt:123"))
    }

    @Test
    fun testMultipleSecretsInOneLine() {
        val text = "auth failed for user joe password=hunter2 token=abc123"
        assertEquals(
            "auth failed for user joe password=*** token=***",
            ReportRedactor.redact(text),
        )
    }

    @Test
    fun testProxyEndpointRedacted() {
        // SEC-01/02 residual: failover logs used to carry the user's
        // private proxy host:port into teleflip_reports.log.
        assertEquals(
            "Proxy benchmark: *** = 123ms",
            ReportRedactor.redact("Proxy benchmark: proxy.example.com:1080 = 123ms"),
        )
        assertEquals(
            "Proxy benchmark: *** = Failed",
            ReportRedactor.redact("Proxy benchmark: 203.0.113.7:443 = Failed"),
        )
        assertEquals(
            "Selected best proxy: *** with latency 99ms",
            ReportRedactor.redact("Selected best proxy: mt.example.org:8443 with latency 99ms"),
        )
        // New index/type phrasing and ordinary host:port text pass through.
        val clean = "Proxy benchmark: #2 (SOCKS5) = 123ms at 12:30 ratio 16:9"
        assertEquals(clean, ReportRedactor.redact(clean))
    }

    @Test
    fun testLongUnbrokenTokenDoesNotHangOrLeak() {
        // Heap slice 4 (Dec 12, 2026): the unbounded key pattern
        // backtracked quadratically on a long separator-free
        // token. This returns promptly now, the token passes
        // through, and a real assignment after it still redacts.
        val token = "x".repeat(40_000)
        assertEquals(token, ReportRedactor.redact(token))
        assertEquals(
            "$token api_key=***",
            ReportRedactor.redact("$token api_key=sekrit123"),
        )
    }
}
