package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidSuggestedPostLabelTest {
    @Test
    fun ordinaryPostRendersNothing() {
        assertNull(PaidSuggestedPostLabel.metaSuffix(false, false).resolveForTest())
        assertNull(PaidSuggestedPostLabel.contentDescription(false, false).resolveForTest())
    }

    @Test
    fun starPaymentIsNamed() {
        assertEquals(
            " · paid suggested post (Stars)",
            PaidSuggestedPostLabel.metaSuffix(true, false).resolveForTest(),
        )
        assertEquals(
            "paid suggested post, paid in Stars",
            PaidSuggestedPostLabel.contentDescription(true, false).resolveForTest(),
        )
    }

    @Test
    fun gramPaymentIsNamed() {
        assertEquals(
            " · paid suggested post (Grams)",
            PaidSuggestedPostLabel.metaSuffix(false, true).resolveForTest(),
        )
        assertEquals(
            "paid suggested post, paid in Grams",
            PaidSuggestedPostLabel.contentDescription(false, true).resolveForTest(),
        )
    }
}
