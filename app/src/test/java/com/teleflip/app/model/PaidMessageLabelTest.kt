package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMessageLabelTest {
    @Test
    fun unpaidMessageRendersNothing() {
        assertNull(PaidMessageLabel.metaSuffix(0L))
        assertNull(PaidMessageLabel.contentDescription(0L))
        assertNull(PaidMessageLabel.metaSuffix(-5L))
    }

    @Test
    fun paidMessageRendersOnMetaLineAndSpokenForm() {
        assertEquals(" · ⭐ 50", PaidMessageLabel.metaSuffix(50L))
        assertEquals(
            "paid message, 50 Stars",
            PaidMessageLabel.contentDescription(50L),
        )
    }

    @Test
    fun singleStarIsSingular() {
        assertEquals(" · ⭐ 1", PaidMessageLabel.metaSuffix(1L))
        assertEquals(
            "paid message, 1 Star",
            PaidMessageLabel.contentDescription(1L),
        )
    }
}
