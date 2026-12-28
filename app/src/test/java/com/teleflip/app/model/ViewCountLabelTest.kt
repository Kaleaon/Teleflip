package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewCountLabelTest {
    @Test
    fun zeroCountsRenderNothing() {
        assertNull(ViewCountLabel.metaSuffix(0, 0).resolveForTest())
        assertNull(ViewCountLabel.contentDescription(0, 0).resolveForTest())
        assertNull(ViewCountLabel.metaSuffix(-1, -2).resolveForTest())
    }

    @Test
    fun viewsOnly() {
        assertEquals(" 👁️ 42", ViewCountLabel.metaSuffix(42, 0).resolveForTest())
        assertEquals("42 views", ViewCountLabel.contentDescription(42, 0).resolveForTest())
    }

    @Test
    fun viewsAndForwards() {
        assertEquals(" 👁️ 1.2K ↗️ 34", ViewCountLabel.metaSuffix(1234, 34).resolveForTest())
        assertEquals(
            "1234 views, forwarded 34 times",
            ViewCountLabel.contentDescription(1234, 34).resolveForTest(),
        )
    }

    @Test
    fun forwardsOnly() {
        assertEquals(" ↗️ 7", ViewCountLabel.metaSuffix(0, 7).resolveForTest())
        assertEquals("forwarded 7 times", ViewCountLabel.contentDescription(0, 7).resolveForTest())
    }

    @Test
    fun repliesOnly() {
        assertEquals(" 💬 5", ViewCountLabel.metaSuffix(0, 0, 5).resolveForTest())
        assertEquals("5 replies", ViewCountLabel.contentDescription(0, 0, 5).resolveForTest())
        assertEquals("1 reply", ViewCountLabel.contentDescription(0, 0, 1).resolveForTest())
        assertNull(ViewCountLabel.metaSuffix(0, 0, -3).resolveForTest())
    }

    @Test
    fun viewsForwardsAndReplies() {
        assertEquals(
            " 👁️ 1.2K ↗️ 34 💬 1.5K",
            ViewCountLabel.metaSuffix(1234, 34, 1500).resolveForTest(),
        )
        assertEquals(
            "1234 views, forwarded 34 times, 1500 replies",
            ViewCountLabel.contentDescription(1234, 34, 1500).resolveForTest(),
        )
    }

    @Test
    fun singularSpokenForms() {
        assertEquals(
            "1 view, forwarded once, 1 reply",
            ViewCountLabel.contentDescription(1, 1, 1).resolveForTest(),
        )
    }

    @Test
    fun compactFormatting() {
        assertEquals("999", ViewCountLabel.compact(999))
        assertEquals("1K", ViewCountLabel.compact(1000))
        assertEquals("1.5K", ViewCountLabel.compact(1500))
        assertEquals("12.3K", ViewCountLabel.compact(12345))
        assertEquals("1M", ViewCountLabel.compact(1_000_000))
        assertEquals("2.5M", ViewCountLabel.compact(2_500_000))
    }
}
