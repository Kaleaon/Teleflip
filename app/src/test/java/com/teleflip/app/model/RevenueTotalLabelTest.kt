package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueTotalLabelTest {
    @Test
    fun totalShowsSuffixAndSpokenHint() {
        assertEquals(
            " · revenue earned",
            RevenueTotalLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "this chat has earned revenue",
            RevenueTotalLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(RevenueTotalLabel.metaSuffix(false).resolveForTest())
        assertNull(RevenueTotalLabel.contentDescription(false).resolveForTest())
    }
}
