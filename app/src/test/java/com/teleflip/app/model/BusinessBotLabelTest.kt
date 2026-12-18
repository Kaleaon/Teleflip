package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessBotLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(false))
        assertNull(BusinessBotLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business bot",
            BusinessBotLabel.metaSuffix(true),
        )
        assertEquals(
            "has business bot",
            BusinessBotLabel.contentDescription(true),
        )
    }
}
