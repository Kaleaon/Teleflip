// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportFlusherTest {
    private fun report(
        id: String = "r1",
        kind: ReportKind = ReportKind.CRASH,
        component: String = "MainActivity",
        message: String = "boom",
        stackTrace: String? = "java.lang.RuntimeException: boom\n\tat Main.onCreate(Main.java:1)",
        logTail: List<String> = listOf("line one", "line two"),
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
        )

    /** A fake queue: [pending] lists what is left, [drop] removes by id and records it. */
    private class FakeQueue(
        reports: List<BugReport>,
    ) {
        val remaining = reports.toMutableList()
        val dropped = mutableListOf<String>()

        fun pending(): List<BugReport> = remaining.toList()

        fun drop(id: String): Boolean {
            dropped.add(id)
            remaining.removeAll { it.id == id }
            return true
        }
    }

    @Test
    fun testFlushSendsOldestFirstAndDropsSent() {
        val queue = FakeQueue(listOf(report("r1"), report("r2")))
        val sent = mutableListOf<String>()
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { r, _, _ ->
                sent.add(r.id)
                SendResult.Sent
            },
        )
        assertEquals(listOf("r1", "r2"), sent)
        assertEquals(listOf("r1", "r2"), queue.dropped)
        assertTrue(queue.remaining.isEmpty())
    }

    @Test
    fun testFlushStopsAtFirstKeptReport() {
        val queue = FakeQueue(listOf(report("r1"), report("r2")))
        var calls = 0
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.KeepQueued
            },
        )
        assertEquals(1, calls)
        assertTrue(queue.dropped.isEmpty())
        assertEquals(2, queue.remaining.size)
    }

    @Test
    fun testFlushDropsTooLargeAndContinues() {
        val queue = FakeQueue(listOf(report("r1"), report("r2")))
        val logs = mutableListOf<String>()
        val results = mutableListOf(SendResult.DropTooLarge, SendResult.Sent)
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { _, _, _ -> results.removeAt(0) },
            log = { logs.add(it) },
        )
        assertEquals(listOf("r1", "r2"), queue.dropped)
        assertTrue(queue.remaining.isEmpty())
        assertEquals(1, logs.size)
        assertTrue(logs[0].contains("r1"))
        assertTrue(logs[0].contains("413"))
    }

    @Test
    fun testFlushRejected422KeepsQueuedLogsAndStops() {
        val queue = FakeQueue(listOf(report("r1"), report("r2")))
        val logs = mutableListOf<String>()
        var calls = 0
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.KeepQueuedRejected
            },
            log = { logs.add(it) },
        )
        assertEquals(1, calls)
        assertTrue(queue.dropped.isEmpty())
        assertEquals(2, queue.remaining.size)
        assertEquals(1, logs.size)
        assertTrue(logs[0].contains("r1"))
        assertTrue(logs[0].contains("422"))
    }

    @Test
    fun testFlushBlankKeySendsNothing() {
        val queue = FakeQueue(listOf(report("r1")))
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "",
        )
        assertTrue(queue.dropped.isEmpty())
        assertEquals(1, queue.remaining.size)
    }

    @Test
    fun testFlushBlankEndpointSendsNothing() {
        val queue = FakeQueue(listOf(report("r1")))
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            endpoint = "",
        )
        assertTrue(queue.dropped.isEmpty())
        assertEquals(1, queue.remaining.size)
    }

    @Test
    fun testFlushEmptyQueueSendsNothing() {
        val queue = FakeQueue(emptyList())
        var calls = 0
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.Sent
            },
        )
        assertEquals(0, calls)
    }

    @Test
    fun testFlushPendingThrowIsSilentNoop() {
        var calls = 0
        ReportFlusher.flush(
            pending = { throw IllegalStateException("queue gone") },
            drop = { true },
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.Sent
            },
        )
        assertEquals(0, calls)
    }

    @Test
    fun testFlushSendThrowKeepsQueuedAndStops() {
        val queue = FakeQueue(listOf(report("r1"), report("r2")))
        var calls = 0
        ReportFlusher.flush(
            pending = queue::pending,
            drop = queue::drop,
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                throw java.io.IOException("network down")
            },
        )
        assertEquals(1, calls)
        assertTrue(queue.dropped.isEmpty())
        assertEquals(2, queue.remaining.size)
    }

    @Test
    fun testFlushSentButDropFailsLogsAndStops() {
        // Dec 24, 2026 duplicate filing: a sent report whose queue
        // drop failed stayed queued and was resent; the walk must
        // surface that and stop instead of walking past it.
        val logs = mutableListOf<String>()
        var calls = 0
        ReportFlusher.flush(
            pending = { listOf(report("r1"), report("r2")) },
            drop = { false },
            appKey = "test-key",
            send = { _, _, _ ->
                calls++
                SendResult.Sent
            },
            log = { logs.add(it) },
        )
        assertEquals(1, calls)
        assertEquals(1, logs.size)
        assertTrue(logs[0].contains("r1"))
        assertTrue(logs[0].contains("drop failed"))
    }
}
