package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewCountLabelTest {
    @Test
    fun zeroCountsRenderNothing() {
        assertNull(ViewCountLabel.metaSuffix(0, 0))
        assertNull(ViewCountLabel.contentDescription(0, 0))
        assertNull(ViewCountLabel.metaSuffix(-1, -2))
    }

    @Test
    fun viewsOnly() {
        assertEquals(" 👁️ 42", ViewCountLabel.metaSuffix(42, 0))
        assertEquals("42 views", ViewCountLabel.contentDescription(42, 0))
    }

    @Test
    fun viewsAndForwards() {
        assertEquals(" 👁️ 1.2K ↗️ 34", ViewCountLabel.metaSuffix(1234, 34))
        assertEquals(
            "1234 views, forwarded 34 times",
            ViewCountLabel.contentDescription(1234, 34),
        )
    }

    @Test
    fun forwardsOnly() {
        assertEquals(" ↗️ 7", ViewCountLabel.metaSuffix(0, 7))
        assertEquals("forwarded 7 times", ViewCountLabel.contentDescription(0, 7))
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
