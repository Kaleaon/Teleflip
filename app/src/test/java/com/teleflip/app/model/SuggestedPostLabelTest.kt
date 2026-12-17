package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SuggestedPostLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(SuggestedPostLabel.metaSuffix("", 0L, 0L))
        assertNull(SuggestedPostLabel.contentDescription("", 0L, 0L))
    }

    @Test
    fun pendingStarPriceIsNamed() {
        assertEquals(
            " · suggested post (pending, 100 Stars)",
            SuggestedPostLabel.metaSuffix("pending", 100L, 0L),
        )
        assertEquals(
            "suggested post, pending, price 100 Stars",
            SuggestedPostLabel.contentDescription("pending", 100L, 0L),
        )
    }

    @Test
    fun gramPriceFormatsHundredths() {
        assertEquals(
            " · suggested post (approved, 1.50 Grams)",
            SuggestedPostLabel.metaSuffix("approved", 0L, 150L),
        )
        assertEquals(
            " · suggested post (declined, 2 Grams)",
            SuggestedPostLabel.metaSuffix("declined", 0L, 200L),
        )
    }

    @Test
    fun unpaidSuggestedPostShowsStateOnly() {
        assertEquals(
            " · suggested post (pending)",
            SuggestedPostLabel.metaSuffix("pending", 0L, 0L),
        )
        assertEquals(
            "suggested post, pending",
            SuggestedPostLabel.contentDescription("pending", 0L, 0L),
        )
    }
}
