package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidSuggestedPostLabelTest {
    @Test
    fun ordinaryPostRendersNothing() {
        assertNull(PaidSuggestedPostLabel.metaSuffix(false, false))
        assertNull(PaidSuggestedPostLabel.contentDescription(false, false))
    }

    @Test
    fun starPaymentIsNamed() {
        assertEquals(
            " · paid suggested post (Stars)",
            PaidSuggestedPostLabel.metaSuffix(true, false),
        )
        assertEquals(
            "paid suggested post, paid in Stars",
            PaidSuggestedPostLabel.contentDescription(true, false),
        )
    }

    @Test
    fun gramPaymentIsNamed() {
        assertEquals(
            " · paid suggested post (Grams)",
            PaidSuggestedPostLabel.metaSuffix(false, true),
        )
        assertEquals(
            "paid suggested post, paid in Grams",
            PaidSuggestedPostLabel.contentDescription(false, true),
        )
    }
}
