// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

class ReportHttpSenderTest {
    private fun report(
        id: String = "r1",
        kind: ReportKind = ReportKind.CRASH,
        component: String = "MainActivity",
        message: String = "boom",
        stackTrace: String? = "java.lang.RuntimeException: boom\n\tat Main.onCreate(Main.java:1)",
        logTail: List<String> = listOf("line one", "line two"),
        breadcrumbs: List<String> = emptyList(),
    ): BugReport =
        BugReport(
            id = id,
            epochMs = 1_700_000_000_000L,
            kind = kind,
            component = component,
            message = message,
            stackTrace = stackTrace,
            logTail = logTail,
            appVersion = "1.1.1",
            appVersionCode = 12,
            deviceModel = "Test",
            deviceApi = 27,
            breadcrumbs = breadcrumbs,
        )

    @Test
    fun testWireJsonHasSchemaV1Shape() {
        val wire = ReportHttpSender.toWireJson(report())
        assertTrue(wire.contains("\"schema\":1"))
        assertTrue(wire.contains("\"id\":\"r1\""))
        assertTrue(wire.contains("\"epochMs\":1700000000000"))
        assertTrue(wire.contains("\"platform\":\"android\""))
        assertTrue(wire.contains("\"appVersion\":\"1.1.1\""))
        assertTrue(wire.contains("\"kind\":\"CRASH\""))
    }

    @Test
    fun testWireJsonCarriesOccurrenceCount() {
        val wire = ReportHttpSender.toWireJson(report().copy(occurrenceCount = 3))
        assertTrue(wire.contains("\"occurrenceCount\":3"))
    }

    @Test
    fun testWireJsonDefaultOccurrenceCountIsOne() {
        val wire = ReportHttpSender.toWireJson(report())
        assertTrue(wire.contains("\"occurrenceCount\":1"))
    }

    @Test
    fun testWireJsonTitleJoinsKindAndComponent() {
        val wire = ReportHttpSender.toWireJson(report(kind = ReportKind.ERROR, component = "TelegramManager"))
        assertTrue(wire.contains("\"title\":\"ERROR in TelegramManager\""))
    }

    @Test
    fun testWireJsonDetailJoinsMessageAndStackTrace() {
        val wire = ReportHttpSender.toWireJson(report())
        assertTrue(wire.contains("\"detail\":\"boom\\njava.lang.RuntimeException: boom\\n\\tat Main.onCreate(Main.java:1)\""))
    }

    @Test
    fun testWireJsonDetailWithoutStackTraceIsMessageOnly() {
        val wire = ReportHttpSender.toWireJson(report(stackTrace = null))
        assertTrue(wire.contains("\"detail\":\"boom\""))
    }

    @Test
    fun testWireJsonDetailWithoutBreadcrumbsHasNoSection() {
        val wire = ReportHttpSender.toWireJson(report())
        assertFalse(wire.contains("Breadcrumbs:"))
    }

    @Test
    fun testWireJsonDetailAppendsBreadcrumbs() {
        val wire =
            ReportHttpSender.toWireJson(
                report(
                    breadcrumbs =
                        listOf(
                            "[12:00:00] lifecycle: app start",
                            "[12:00:01] telegram: online",
                        ),
                ),
            )
        assertTrue(
            wire.contains(
                "\"detail\":\"boom\\njava.lang.RuntimeException: boom\\n\\tat Main.onCreate(Main.java:1)" +
                    "\\nBreadcrumbs:\\n[12:00:00] lifecycle: app start\\n[12:00:01] telegram: online\"",
            ),
        )
    }

    @Test
    fun testWireJsonDetailKeepsLast20Breadcrumbs() {
        val crumbs = (1..25).map { index -> "crumb-" + index.toString().padStart(2, '0') }
        val wire = ReportHttpSender.toWireJson(report(breadcrumbs = crumbs))
        assertTrue(wire.contains("crumb-25"))
        assertTrue(wire.contains("crumb-06"))
        assertFalse(wire.contains("crumb-05"))
    }

    @Test
    fun testWireJsonLogTailIsAList() {
        val wire = ReportHttpSender.toWireJson(report())
        assertTrue(wire.contains("\"logTail\":[\"line one\",\"line two\"]"))
    }

    @Test
    fun testWireJsonContextNamesTeleFlip() {
        val wire = ReportHttpSender.toWireJson(report())
        assertTrue(wire.contains("\"context\":{\"app\":\"TeleFlip\",\"deviceModel\":\"Test\",\"deviceApi\":27,\"appVersionCode\":12}"))
    }

    @Test
    fun testWireJsonHasNoTeleFlipOnlyFields() {
        val wire = ReportHttpSender.toWireJson(report())
        assertFalse(wire.contains("\"component\""))
        assertFalse(wire.contains("\"stackTrace\""))
        assertFalse(wire.contains("\"message\""))
    }

    @Test
    fun testSendPostsToDefaultEndpointWithBearerKey() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        val sent = ReportHttpSender.send(report(), "test-key", connectionFactory = factory::create)
        assertEquals(SendResult.Sent, sent)
        assertEquals(1, factory.calls)
        val connection = factory.connections.single()
        assertEquals(ReportHttpSender.DEFAULT_ENDPOINT, connection.url.toString())
        assertEquals("POST", connection.requestMethod)
        assertEquals("application/json", connection.requestHeaders["Content-Type"])
        assertEquals("Bearer test-key", connection.requestHeaders["Authorization"])
        assertEquals(ReportHttpSender.toWireJson(report()), connection.bodyText())
    }

    @Test
    fun testSendToCustomEndpointUsesThatEndpoint() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        val endpoint = "http://127.0.0.1:18782/report"
        val sent = ReportHttpSender.send(report(), "key", endpoint, factory::create)
        assertEquals(SendResult.Sent, sent)
        assertEquals(endpoint, factory.connections.single().url.toString())
    }

    @Test
    fun testSend200ReturnsSent() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        assertEquals(SendResult.Sent, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
    }

    @Test
    fun testSendRepeat200ReturnsSent() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        assertEquals(SendResult.Sent, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
        assertEquals(SendResult.Sent, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
        assertEquals(2, factory.calls)
    }

    @Test
    fun testSend401KeepsQueuedWithoutRetry() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_UNAUTHORIZED))
        assertEquals(SendResult.KeepQueued, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
        assertEquals(1, factory.calls)
    }

    @Test
    fun testSend422KeepsQueuedRejectedWithoutRetry() {
        val factory = FakeFactory(listOf(HTTP_UNPROCESSABLE_ENTITY))
        assertEquals(SendResult.KeepQueuedRejected, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
        assertEquals(1, factory.calls)
    }

    @Test
    fun testSend500KeepsQueuedWithoutRetry() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_INTERNAL_ERROR))
        assertEquals(SendResult.KeepQueued, ReportHttpSender.send(report(), "key", connectionFactory = factory::create))
        assertEquals(1, factory.calls)
    }

    @Test
    fun testSendThrownExceptionKeepsQueued() {
        var calls = 0
        val throwing: (URL) -> HttpURLConnection = {
            calls++
            throw IOException("network down")
        }
        assertEquals(SendResult.KeepQueued, ReportHttpSender.send(report(), "key", connectionFactory = throwing))
        assertEquals(1, calls)
    }

    @Test
    fun testSend413RetriesTruncatedOnceThenSends() {
        val big = report(message = "x".repeat(40_000), stackTrace = null, logTail = (1..200).map { "log line $it" })
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_ENTITY_TOO_LARGE, HttpURLConnection.HTTP_OK))
        assertEquals(SendResult.Sent, ReportHttpSender.send(big, "key", connectionFactory = factory::create))
        assertEquals(2, factory.calls)
        val firstBody = factory.connections[0].bodyText()
        val secondBody = factory.connections[1].bodyText()
        assertTrue(secondBody.length < firstBody.length)
        assertTrue(secondBody.contains("[truncated for retry]"))
        assertTrue(secondBody.contains("\"log line 200\""))
        assertFalse(secondBody.contains("\"log line 1\""))
    }

    @Test
    fun testSendStill413AfterRetryDropsTooLarge() {
        val big = report(message = "x".repeat(40_000), stackTrace = null)
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_ENTITY_TOO_LARGE))
        assertEquals(SendResult.DropTooLarge, ReportHttpSender.send(big, "key", connectionFactory = factory::create))
        assertEquals(2, factory.calls)
    }

    @Test
    fun testSendBlankKeyIsNoop() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        assertEquals(SendResult.KeepQueued, ReportHttpSender.send(report(), "", connectionFactory = factory::create))
        assertEquals(0, factory.calls)
    }

    @Test
    fun testSendBlankEndpointIsNoop() {
        val factory = FakeFactory(listOf(HttpURLConnection.HTTP_OK))
        assertEquals(
            SendResult.KeepQueued,
            ReportHttpSender.send(report(), "key", endpoint = "", connectionFactory = factory::create),
        )
        assertEquals(0, factory.calls)
    }

    @Test
    fun testTruncatedWireJsonCapsDetailAndLogTail() {
        val big = report(message = "x".repeat(40_000), stackTrace = null, logTail = (1..200).map { "log line $it" })
        val wire = ReportHttpSender.toWireJson(big, truncated = true)
        assertTrue(wire.contains("[truncated for retry]"))
        assertFalse(wire.contains("log line 1\""))
        assertTrue(wire.contains("log line 200\""))
    }

    /** Hands out scripted fake connections in order; repeats the last code. */
    private class FakeFactory(
        private val codes: List<Int>,
    ) {
        val connections = mutableListOf<FakeReportConnection>()
        var calls: Int = 0
            private set

        fun create(url: URL): HttpURLConnection {
            val code = codes.getOrElse(calls) { codes.last() }
            calls++
            val connection = FakeReportConnection(url, code)
            connections.add(connection)
            return connection
        }
    }

    /** Records the request (method, headers, body) and answers with a scripted code. */
    private class FakeReportConnection(
        url: URL,
        private val code: Int,
    ) : HttpURLConnection(url) {
        private val bodyStream = ByteArrayOutputStream()
        val requestHeaders = mutableMapOf<String, String>()

        fun bodyText(): String = bodyStream.toString(Charsets.UTF_8)

        override fun connect() = Unit

        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int = code

        override fun getOutputStream(): OutputStream = bodyStream

        override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))

        override fun getErrorStream(): InputStream? = null

        override fun setRequestProperty(
            key: String?,
            value: String?,
        ) {
            if (key != null && value != null) requestHeaders[key] = value
            super.setRequestProperty(key, value)
        }
    }

    private companion object {
        /** No `HttpURLConnection` constant exists for 422. */
        const val HTTP_UNPROCESSABLE_ENTITY: Int = 422
    }
}
