// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadcrumbsTest {
    // Fixed clock (epoch) so entries are deterministic apart from
    // the timezone-dependent hour — assertions match the time with
    // a pattern, never a literal.
    private fun ring(): Breadcrumbs = Breadcrumbs(clock = { 0L })

    @Test
    fun testRecordKeepsCategoryAndMessage() {
        val breadcrumbs = ring()
        breadcrumbs.record("lifecycle", "app start")
        val snapshot = breadcrumbs.snapshot()
        assertEquals(1, snapshot.size)
        assertTrue(snapshot[0].matches(Regex("\\[\\d{2}:\\d{2}:\\d{2}\\] lifecycle: app start")))
    }

    @Test
    fun testSnapshotIsOldestFirst() {
        val breadcrumbs = ring()
        breadcrumbs.record("lifecycle", "first")
        breadcrumbs.record("telegram", "second")
        val snapshot = breadcrumbs.snapshot()
        assertEquals(2, snapshot.size)
        assertTrue(snapshot[0].endsWith("lifecycle: first"))
        assertTrue(snapshot[1].endsWith("telegram: second"))
    }

    @Test
    fun testCapEvictsOldest() {
        val breadcrumbs = ring()
        for (index in 1..Breadcrumbs.MAX_BREADCRUMBS + 1) {
            breadcrumbs.record("test", "entry $index")
        }
        assertEquals(Breadcrumbs.MAX_BREADCRUMBS, breadcrumbs.size())
        val snapshot = breadcrumbs.snapshot()
        assertTrue(snapshot.first().endsWith("entry 2"))
        assertTrue(snapshot.last().endsWith("entry ${Breadcrumbs.MAX_BREADCRUMBS + 1}"))
    }

    @Test
    fun testLongEntryCappedAt240Chars() {
        val breadcrumbs = ring()
        breadcrumbs.record("test", "x".repeat(300))
        val snapshot = breadcrumbs.snapshot()
        assertEquals(1, snapshot.size)
        assertEquals(Breadcrumbs.MAX_ENTRY_CHARS, snapshot[0].length)
    }

    @Test
    fun testRecordRedactsSecrets() {
        val breadcrumbs = ring()
        breadcrumbs.record("test", "login failed api_hash=abcdef0123456789 phone +15551234567")
        val snapshot = breadcrumbs.snapshot()
        assertEquals(1, snapshot.size)
        assertFalse(snapshot[0].contains("abcdef0123456789"))
        assertFalse(snapshot[0].contains("+15551234567"))
        assertTrue(snapshot[0].contains("***"))
    }

    @Test
    fun testSnapshotIsACopy() {
        val breadcrumbs = ring()
        breadcrumbs.record("lifecycle", "one")
        val first = breadcrumbs.snapshot()
        breadcrumbs.record("lifecycle", "two")
        assertEquals(1, first.size)
        assertEquals(2, breadcrumbs.size())
    }

    @Test
    fun testClearEmptiesRing() {
        val breadcrumbs = ring()
        breadcrumbs.record("lifecycle", "one")
        breadcrumbs.clear()
        assertEquals(0, breadcrumbs.size())
        assertTrue(breadcrumbs.snapshot().isEmpty())
    }
}
