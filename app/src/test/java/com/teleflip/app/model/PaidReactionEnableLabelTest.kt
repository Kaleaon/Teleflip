package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidReactionEnableLabelTest {
    @Test
    fun canEnableShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can enable paid reactions",
            PaidReactionEnableLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can enable paid reactions",
            PaidReactionEnableLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(PaidReactionEnableLabel.metaSuffix(false).resolveForTest())
        assertNull(PaidReactionEnableLabel.contentDescription(false).resolveForTest())
    }
}
