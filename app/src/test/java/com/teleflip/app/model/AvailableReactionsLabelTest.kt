package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AvailableReactionsLabelTest {
    @Test
    fun limitedSetIsMarked() {
        assertEquals(
            " · reactions limited",
            AvailableReactionsLabel.metaSuffix(1),
        )
        assertEquals(
            "reactions limited to a set",
            AvailableReactionsLabel.contentDescription(1),
        )
    }

    @Test
    fun emptySetMeansReactionsOff() {
        assertEquals(
            " · no reactions",
            AvailableReactionsLabel.metaSuffix(2),
        )
        assertEquals(
            "reactions turned off",
            AvailableReactionsLabel.contentDescription(2),
        )
    }

    @Test
    fun allReactionsRenderNothing() {
        assertNull(AvailableReactionsLabel.metaSuffix(0))
        assertNull(AvailableReactionsLabel.contentDescription(0))
        assertNull(AvailableReactionsLabel.metaSuffix(99))
        assertNull(AvailableReactionsLabel.contentDescription(99))
    }
}
