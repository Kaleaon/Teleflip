package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMediaAllowedLabelTest {
    @Test
    fun allowedShowsSuffixAndSpokenHint() {
        assertEquals(
            " · paid media allowed",
            PaidMediaAllowedLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "paid media allowed",
            PaidMediaAllowedLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun notAllowedOrUnknownRendersNothing() {
        assertNull(PaidMediaAllowedLabel.metaSuffix(false).resolveForTest())
        assertNull(PaidMediaAllowedLabel.contentDescription(false).resolveForTest())
    }
}
