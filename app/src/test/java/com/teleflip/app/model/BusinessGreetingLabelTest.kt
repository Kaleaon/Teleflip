package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessGreetingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessGreetingLabel.metaSuffix(false))
        assertNull(BusinessGreetingLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business greeting",
            BusinessGreetingLabel.metaSuffix(true),
        )
        assertEquals(
            "business greeting",
            BusinessGreetingLabel.contentDescription(true),
        )
    }
}
