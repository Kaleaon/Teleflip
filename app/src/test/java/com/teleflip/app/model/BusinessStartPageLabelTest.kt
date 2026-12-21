package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessStartPageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessStartPageLabel.metaSuffix(false))
        assertNull(BusinessStartPageLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business start page",
            BusinessStartPageLabel.metaSuffix(true),
        )
        assertEquals(
            "business start page",
            BusinessStartPageLabel.contentDescription(true),
        )
    }
}
