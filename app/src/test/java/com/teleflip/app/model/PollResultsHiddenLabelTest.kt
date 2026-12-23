package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollResultsHiddenLabelTest {
    @Test
    fun visibleResultsRenderNothing() {
        assertNull(PollResultsHiddenLabel.badgeSuffix(false))
        assertNull(PollResultsHiddenLabel.contentDescription(false))
    }

    @Test
    fun hiddenResultsAreNamed() {
        assertEquals(
            " · Results hidden",
            PollResultsHiddenLabel.badgeSuffix(true),
        )
        assertEquals(
            "results are hidden until you vote",
            PollResultsHiddenLabel.contentDescription(true),
        )
    }
}
