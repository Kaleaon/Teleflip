package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AvailableReactionsLabelTest {
    @Test
    fun limitedSetIsMarked() {
        assertEquals(
            " · reactions limited",
            AvailableReactionsLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "reactions limited to a set",
            AvailableReactionsLabel.contentDescription(1).resolveForTest(),
        )
    }

    @Test
    fun emptySetMeansReactionsOff() {
        assertEquals(
            " · no reactions",
            AvailableReactionsLabel.metaSuffix(2).resolveForTest(),
        )
        assertEquals(
            "reactions turned off",
            AvailableReactionsLabel.contentDescription(2).resolveForTest(),
        )
    }

    @Test
    fun allReactionsRenderNothing() {
        assertNull(AvailableReactionsLabel.metaSuffix(0).resolveForTest())
        assertNull(AvailableReactionsLabel.contentDescription(0).resolveForTest())
        assertNull(AvailableReactionsLabel.metaSuffix(99).resolveForTest())
        assertNull(AvailableReactionsLabel.contentDescription(99).resolveForTest())
    }
}
