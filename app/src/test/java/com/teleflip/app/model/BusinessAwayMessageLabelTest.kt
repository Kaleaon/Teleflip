package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessAwayMessageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessAwayMessageLabel.metaSuffix(false))
        assertNull(BusinessAwayMessageLabel.contentDescription(false))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, false))
        assertEquals(0, BusinessAwayMessageLabel.stateOf(false, true))
        assertEquals(1, BusinessAwayMessageLabel.stateOf(true, false))
        assertEquals(2, BusinessAwayMessageLabel.stateOf(true, true))
        assertNull(BusinessAwayMessageLabel.offlineOnlyMetaSuffix(false))
        assertNull(BusinessAwayMessageLabel.offlineOnlyContentDescription(false))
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
        assertEquals(
            " \u00b7 away message offline only",
            BusinessAwayMessageLabel.offlineOnlyMetaSuffix(true),
        )
        assertEquals(
            "away message offline only",
            BusinessAwayMessageLabel.offlineOnlyContentDescription(true),
        )
    }
}
