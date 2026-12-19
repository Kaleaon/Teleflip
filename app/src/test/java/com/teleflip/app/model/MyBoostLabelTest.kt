package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MyBoostLabelTest {
    @Test
    fun ownBoostsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 boost from you",
            MyBoostLabel.metaSuffix(1),
        )
        assertEquals(
            "2 boosts from you",
            MyBoostLabel.contentDescription(2),
        )
    }

    @Test
    fun noOwnBoostsRendersNothing() {
        assertNull(MyBoostLabel.metaSuffix(0))
        assertNull(MyBoostLabel.contentDescription(0))
        assertNull(MyBoostLabel.metaSuffix(-1))
    }
}
