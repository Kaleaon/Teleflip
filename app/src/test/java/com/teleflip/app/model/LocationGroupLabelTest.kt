package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationGroupLabelTest {
    @Test
    fun locationGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 location group",
            LocationGroupLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "location group",
            LocationGroupLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(LocationGroupLabel.metaSuffix(false).resolveForTest())
        assertNull(LocationGroupLabel.contentDescription(false).resolveForTest())
    }
}
