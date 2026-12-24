// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ReportQueueTest {
    private fun newQueue(): Pair<ReportQueue, File> {
        val dir = Files.createTempDirectory("report-queue-test").toFile()
        return ReportQueue(dir) to dir
    }

    private fun sample(id: String): BugReport =
        BugReport(
            id = id,
            epochMs = 1764834000000L,
            kind = ReportKind.CRASH,
            component = "ChatList",
            message = "boom",
            stackTrace = "java.lang.RuntimeException: boom",
            logTail = listOf("[2026-12-04 05:10:00.000] [ERROR] [Chat] boom"),
            appVersion = "1.1.0",
            appVersionCode = 11,
            deviceModel = "SC3218",
            deviceApi = 26,
        )

    @Test
    fun testEmptyQueuePendingIsEmpty() {
        val (queue, _) = newQueue()
        assertTrue(queue.pending().isEmpty())
    }

    @Test
    fun testEnqueueThenPendingRoundTrip() {
        val (queue, _) = newQueue()
        assertTrue(queue.enqueue(sample("r1")))
        assertTrue(queue.enqueue(sample("r2")))
        val pending = queue.pending()
        assertEquals(listOf("r1", "r2"), pending.map { it.id })
        assertEquals(ReportKind.CRASH, pending[0].kind)
    }

    @Test
    fun testEnqueueRedactsSecrets() {
        val (queue, _) = newQueue()
        val leaky =
            sample("r1").copy(
                message = "login failed api_hash=abcdef0123456789 phone +15551234567",
                stackTrace = "at Login.submit(password=hunter2)",
            )
        assertTrue(queue.enqueue(leaky))
        val pending = queue.pending()
        assertEquals(1, pending.size)
        assertTrue(!pending[0].message.contains("abcdef0123456789"))
        assertTrue(!pending[0].message.contains("+15551234567"))
        assertTrue(pending[0].message.contains("api_hash=***"))
        assertTrue(!pending[0].stackTrace!!.contains("hunter2"))
        assertTrue(pending[0].stackTrace!!.contains("password=***"))
    }

    @Test
    fun testRemoveDropsOnlyNamedIds() {
        val (queue, _) = newQueue()
        queue.enqueue(sample("r1"))
        queue.enqueue(sample("r2"))
        queue.enqueue(sample("r3"))
        assertTrue(queue.remove(setOf("r1", "r3")))
        assertEquals(listOf("r2"), queue.pending().map { it.id })
    }

    @Test
    fun testRemoveKeepsCorruptLines() {
        val (queue, dir) = newQueue()
        queue.enqueue(sample("r1"))
        File(dir, ReportQueue.QUEUE_FILE_NAME).appendText("this is not json\n", Charsets.UTF_8)
        assertTrue(queue.remove(setOf("r1")))
        assertTrue(queue.pending().isEmpty())
        // The corrupt line survives the remove; the file is not empty.
        assertTrue(File(dir, ReportQueue.QUEUE_FILE_NAME).readText(Charsets.UTF_8).contains("not json"))
    }

    @Test
    fun testClearEmptiesQueue() {
        val (queue, _) = newQueue()
        queue.enqueue(sample("r1"))
        assertTrue(queue.clear())
        assertTrue(queue.pending().isEmpty())
        assertTrue(queue.clear())
    }

    @Test
    fun testPendingSkipsCorruptLines() {
        val (queue, dir) = newQueue()
        queue.enqueue(sample("r1"))
        File(dir, ReportQueue.QUEUE_FILE_NAME).appendText("garbage\n{\"schema\":99}\n", Charsets.UTF_8)
        queue.enqueue(sample("r2"))
        assertEquals(listOf("r1", "r2"), queue.pending().map { it.id })
    }

    @Test
    fun testCountCapDropsOldestFirst() {
        val (queue, _) = newQueue()
        for (i in 1..ReportQueue.MAX_REPORTS + 5) {
            assertTrue(queue.enqueue(sample("r$i")))
        }
        val pending = queue.pending()
        assertEquals(ReportQueue.MAX_REPORTS, pending.size)
        assertEquals("r6", pending.first().id)
        assertEquals("r${ReportQueue.MAX_REPORTS + 5}", pending.last().id)
    }

    @Test
    fun testPendingBoundedAtMaxReports() {
        // Heap slice 4 (Dec 12, 2026): a queue file that somehow
        // grew past the cap must not make pending() allocate
        // without bound — it streams and stops at MAX_REPORTS.
        val (queue, dir) = newQueue()
        val file = File(dir, ReportQueue.QUEUE_FILE_NAME)
        for (i in 0 until ReportQueue.MAX_REPORTS + 5) {
            file.appendText(BugReportJson.encode(sample("r$i")) + "\n", Charsets.UTF_8)
        }
        val pending = queue.pending()
        assertEquals(ReportQueue.MAX_REPORTS, pending.size)
        assertEquals("r0", pending.first().id)
        assertEquals("r${ReportQueue.MAX_REPORTS - 1}", pending.last().id)
    }

    @Test
    fun testByteCapDropsOldestFirst() {
        val (queue, dir) = newQueue()
        val big = "x".repeat(40_000)
        for (i in 1..10) {
            assertTrue(queue.enqueue(sample("r$i").copy(message = big)))
        }
        val file = File(dir, ReportQueue.QUEUE_FILE_NAME)
        assertTrue(file.length() <= ReportQueue.MAX_QUEUE_BYTES)
        val pending = queue.pending()
        assertTrue(pending.size < 10)
        assertEquals("r10", pending.last().id)
    }

    @Test
    fun testPendingMailtoUris() {
        val (queue, _) = newQueue()
        assertTrue(queue.pendingMailtoUris().isEmpty())
        queue.enqueue(sample("r1"))
        queue.enqueue(sample("r2").copy(component = "Login"))
        val uris = queue.pendingMailtoUris()
        assertEquals(2, uris.size)
        assertTrue(uris[0].startsWith("mailto:tinker-ai@muse.ai?subject="))
        assertTrue(uris[1].startsWith("mailto:tinker-ai@muse.ai?subject="))
        assertTrue(uris[0] != uris[1])
    }

    @Test
    fun testDuplicateFingerprintBumpsCountInPlace() {
        val (queue, _) = newQueue()
        val first = sample("r1").copy(fingerprint = "aa11bb22", epochMs = 1764834000000L)
        val second = sample("r2").copy(fingerprint = "aa11bb22", epochMs = 1764834001000L)
        val third = sample("r3").copy(fingerprint = "aa11bb22", epochMs = 1764834002000L)
        assertTrue(queue.enqueue(first))
        assertTrue(queue.enqueue(second))
        assertTrue(queue.enqueue(third))
        val pending = queue.pending()
        assertEquals(1, pending.size)
        // The first occurrence's line survives with only the count
        // bumped: id + epochMs are the endpoint's dedup key, so a
        // resend after a lost ack/drop files once (Dec 24, 2026
        // duplicate: same capture at occurrenceCount 1 then 2).
        assertEquals("r1", pending[0].id)
        assertEquals(3, pending[0].occurrenceCount)
        assertEquals(1764834000000L, pending[0].epochMs)
        assertEquals("aa11bb22", pending[0].fingerprint)
    }

    @Test
    fun testDifferentFingerprintAppends() {
        val (queue, _) = newQueue()
        assertTrue(queue.enqueue(sample("r1").copy(fingerprint = "aa11bb22")))
        assertTrue(queue.enqueue(sample("r2").copy(fingerprint = "cc33dd44")))
        val pending = queue.pending()
        assertEquals(listOf("r1", "r2"), pending.map { it.id })
        assertEquals(listOf(1, 1), pending.map { it.occurrenceCount })
    }

    @Test
    fun testEmptyFingerprintNeverDedups() {
        val (queue, _) = newQueue()
        // Queue lines written before the port carry no fingerprint;
        // they must not collapse into one another.
        assertTrue(queue.enqueue(sample("r1")))
        assertTrue(queue.enqueue(sample("r2")))
        assertEquals(listOf("r1", "r2"), queue.pending().map { it.id })
    }

    @Test
    fun testCrashLoopCostsOneSlot() {
        val (queue, _) = newQueue()
        for (i in 1..ReportQueue.MAX_REPORTS + 5) {
            assertTrue(queue.enqueue(sample("r$i").copy(fingerprint = "aa11bb22")))
        }
        val pending = queue.pending()
        assertEquals(1, pending.size)
        assertEquals("r1", pending[0].id)
        assertEquals(ReportQueue.MAX_REPORTS + 5, pending[0].occurrenceCount)
    }

    @Test
    fun testEnqueueToUnwritableDirReturnsFalse() {
        val file = Files.createTempFile("not-a-dir", ".tmp").toFile()
        val queue = ReportQueue(file)
        assertFalse(queue.enqueue(sample("r1")))
        assertTrue(queue.pending().isEmpty())
    }

    @Test
    fun testSinglePassDedupAndCapEnforcementTogether() {
        val (queue, dir) = newQueue()
        val file = File(dir, ReportQueue.QUEUE_FILE_NAME)
        // Seed the file directly above MAX_REPORTS with a known fingerprint near the tail.
        val totalSeeded = ReportQueue.MAX_REPORTS + 4
        for (i in 1..totalSeeded) {
            val fp = if (i == totalSeeded) "dup-fp-001" else "unique-fp-$i"
            file.appendText(
                BugReportJson.encode(sample("r$i").copy(fingerprint = fp, epochMs = 1_764_834_000_000L + i)) + "\n",
                Charsets.UTF_8,
            )
        }
        // One enqueue should bump the matching fingerprint AND enforce MAX_REPORTS in a single pass.
        assertTrue(queue.enqueue(sample("r-new").copy(fingerprint = "dup-fp-001", epochMs = 1_764_834_999_000L)))
        val pending = queue.pending()
        assertEquals(ReportQueue.MAX_REPORTS, pending.size)
        assertEquals("r5", pending.first().id)
        val bumped = pending.last()
        assertEquals("r$totalSeeded", bumped.id)
        assertEquals(2, bumped.occurrenceCount)
        assertEquals(1_764_834_000_000L + totalSeeded, bumped.epochMs)
        assertFalse(File(dir, "${ReportQueue.QUEUE_FILE_NAME}.tmp").exists())
    }
}
