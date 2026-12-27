package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLocationViewedLabelTest {
    @Test
    fun viewedAddsSuffixAndSpokenNote() {
        assertEquals(
            " \u00b7 viewed",
            LiveLocationViewedLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "[Live location], live location viewed",
            LiveLocationViewedLabel.contentDescription(
                true,
                "[Live location]",
            ).resolveForTest(),
        )
    }

    @Test
    fun notViewedRendersNothing() {
        assertNull(LiveLocationViewedLabel.metaSuffix(false).resolveForTest())
        assertNull(
            LiveLocationViewedLabel.contentDescription(
                false,
                "[Live location]",
            ).resolveForTest(),
        )
    }
}
