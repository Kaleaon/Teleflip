// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportTest {
    private fun sample(
        message: String = "NullPointerException in chat list",
        stackTrace: String? = "java.lang.NullPointerException\n\tat com.teleflip.app.MainActivity.onCreate(MainActivity.kt:123)",
        logTail: List<String> = listOf("[2026-12-04 05:10:00.000] [ERROR] [Chat] load failed"),
    ): BugReport =
        BugReport(
            id = "report-1",
            epochMs = 1764834000000L,
            kind = ReportKind.CRASH,
            component = "ChatList",
            message = message,
            stackTrace = stackTrace,
            logTail = logTail,
            appVersion = "1.1.0",
            appVersionCode = 11,
            deviceModel = "SC3218",
            deviceApi = 26,
        )

    @Test
    fun testRoundTrip() {
        val report = sample()
        val decoded = BugReportJson.decode(BugReportJson.encode(report))
        assertEquals(report, decoded)
    }

    @Test
    fun testRoundTripNullStackTraceAndEmptyTail() {
        val report = sample(stackTrace = null, logTail = emptyList())
        val decoded = BugReportJson.decode(BugReportJson.encode(report))
        assertEquals(report, decoded)
    }

    @Test
    fun testRoundTripEscapesQuotesNewlinesAndUnicode() {
        val report =
            sample(
                message = "Failed \"quoted\" \\ backslash\nnewline\ttab ☃ snowman",
                stackTrace = "line1\nline2 \"quoted\"",
                logTail = listOf("tail \"quoted\" \\ end", ""),
            )
        val decoded = BugReportJson.decode(BugReportJson.encode(report))
        assertEquals(report, decoded)
    }

    @Test
    fun testRoundTripErrorKind() {
        val report = sample().copy(kind = ReportKind.ERROR)
        val decoded = BugReportJson.decode(BugReportJson.encode(report))
        assertEquals(ReportKind.ERROR, decoded?.kind)
    }

    @Test
    fun testDecodeRejectsGarbage() {
        assertNull(BugReportJson.decode(""))
        assertNull(BugReportJson.decode("not json at all"))
        assertNull(BugReportJson.decode("{"))
        assertNull(BugReportJson.decode("{\"schema\":1}"))
    }

    @Test
    fun testDecodeRejectsWrongSchema() {
        val line = BugReportJson.encode(sample()).replace("\"schema\":1", "\"schema\":2")
        assertNull(BugReportJson.decode(line))
    }

    @Test
    fun testDecodeRejectsUnknownKind() {
        val line = BugReportJson.encode(sample()).replace("\"kind\":\"CRASH\"", "\"kind\":\"PANIC\"")
        assertNull(BugReportJson.decode(line))
    }

    @Test
    fun testDecodeRejectsMissingField() {
        val line = BugReportJson.encode(sample()).replace(",\"component\":\"ChatList\"", "")
        assertNull(BugReportJson.decode(line))
    }

    @Test
    fun testEncodedLineIsSingleLine() {
        val line = BugReportJson.encode(sample(message = "one\ntwo\nthree"))
        assertTrue("Encoded report must be one JSON line", line.lines().size == 1)
    }

    @Test
    fun testCreateAssignsIdAndTime() {
        val report =
            BugReport.create(
                BugReportDetails(
                    kind = ReportKind.ERROR,
                    component = "Update",
                    message = "check failed",
                    stackTrace = null,
                    logTail = emptyList(),
                    appVersion = "1.1.0",
                    appVersionCode = 11,
                    deviceModel = "SC3218",
                    deviceApi = 26,
                ),
            )
        assertTrue(report.id.isNotEmpty())
        assertTrue(report.epochMs > 0)
    }
}
