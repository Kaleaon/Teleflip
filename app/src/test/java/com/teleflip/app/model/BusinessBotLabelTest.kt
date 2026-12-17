package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessBotLabelTest {
    @Test
    fun noBusinessBotRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(0L))
        assertNull(BusinessBotLabel.contentDescription(0L))
        assertNull(BusinessBotLabel.metaSuffix(-1L))
    }

    @Test
    fun businessBotIsNamed() {
        assertEquals(
            " · via business bot",
            BusinessBotLabel.metaSuffix(123456789L),
        )
        assertEquals(
            "sent via a business bot",
            BusinessBotLabel.contentDescription(123456789L),
        )
    }
}
