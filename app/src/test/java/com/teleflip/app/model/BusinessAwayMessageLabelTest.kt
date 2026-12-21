package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessAwayMessageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessAwayMessageLabel.metaSuffix(false))
        assertNull(BusinessAwayMessageLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business away message",
            BusinessAwayMessageLabel.metaSuffix(true),
        )
        assertEquals(
            "business away message",
            BusinessAwayMessageLabel.contentDescription(true),
        )
    }
}
