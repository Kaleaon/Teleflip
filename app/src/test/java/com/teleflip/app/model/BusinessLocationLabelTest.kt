package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessLocationLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessLocationLabel.metaSuffix(false))
        assertNull(BusinessLocationLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business location",
            BusinessLocationLabel.metaSuffix(true),
        )
        assertEquals(
            "business location",
            BusinessLocationLabel.contentDescription(true),
        )
    }
}
