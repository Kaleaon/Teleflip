package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLocationViewedLabelTest {
    @Test
    fun viewedAddsSuffixAndSpokenNote() {
        assertEquals(
            " \u00b7 viewed",
            LiveLocationViewedLabel.metaSuffix(true),
        )
        assertEquals(
            "[Live location], live location viewed",
            LiveLocationViewedLabel.contentDescription(
                true,
                "[Live location]",
            ),
        )
    }

    @Test
    fun notViewedRendersNothing() {
        assertNull(LiveLocationViewedLabel.metaSuffix(false))
        assertNull(
            LiveLocationViewedLabel.contentDescription(
                false,
                "[Live location]",
            ),
        )
    }
}
