package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessInfoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessInfoLabel.metaSuffix(false))
        assertNull(BusinessInfoLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business info",
            BusinessInfoLabel.metaSuffix(true),
        )
        assertEquals(
            "business info",
            BusinessInfoLabel.contentDescription(true),
        )
    }
}
