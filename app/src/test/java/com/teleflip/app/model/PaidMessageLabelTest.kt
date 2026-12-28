package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMessageLabelTest {
    @Test
    fun unpaidMessageRendersNothing() {
        assertNull(PaidMessageLabel.metaSuffix(0L).resolveForTest())
        assertNull(PaidMessageLabel.contentDescription(0L).resolveForTest())
        assertNull(PaidMessageLabel.metaSuffix(-5L).resolveForTest())
    }

    @Test
    fun paidMessageRendersOnMetaLineAndSpokenForm() {
        assertEquals(" · ⭐ 50", PaidMessageLabel.metaSuffix(50L).resolveForTest())
        assertEquals(
            "paid message, 50 Stars",
            PaidMessageLabel.contentDescription(50L).resolveForTest(),
        )
    }

    @Test
    fun singleStarIsSingular() {
        assertEquals(" · ⭐ 1", PaidMessageLabel.metaSuffix(1L).resolveForTest())
        assertEquals(
            "paid message, 1 Star",
            PaidMessageLabel.contentDescription(1L).resolveForTest(),
        )
    }
}
