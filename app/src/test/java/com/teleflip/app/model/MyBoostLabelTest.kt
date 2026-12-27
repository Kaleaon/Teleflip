package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MyBoostLabelTest {
    @Test
    fun ownBoostsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 boost from you",
            MyBoostLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "2 boosts from you",
            MyBoostLabel.contentDescription(2).resolveForTest(),
        )
    }

    @Test
    fun noOwnBoostsRendersNothing() {
        assertNull(MyBoostLabel.metaSuffix(0).resolveForTest())
        assertNull(MyBoostLabel.contentDescription(0).resolveForTest())
        assertNull(MyBoostLabel.metaSuffix(-1).resolveForTest())
    }
}
