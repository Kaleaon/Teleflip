package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnrestrictBoostLabelTest {
    @Test
    fun neededBoostsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 boost to unrestrict",
            UnrestrictBoostLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "3 boosts to unrestrict",
            UnrestrictBoostLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun noneNeededRendersNothing() {
        assertNull(UnrestrictBoostLabel.metaSuffix(0).resolveForTest())
        assertNull(UnrestrictBoostLabel.contentDescription(0).resolveForTest())
        assertNull(UnrestrictBoostLabel.metaSuffix(-1).resolveForTest())
    }
}
