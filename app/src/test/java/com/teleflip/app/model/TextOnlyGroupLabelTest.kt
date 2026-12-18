package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextOnlyGroupLabelTest {
    @Test
    fun textOnlyAddsSuffixAndSpokenNote() {
        assertEquals(
            " · text-only",
            TextOnlyGroupLabel.metaSuffix(true),
        )
        assertEquals(
            "text-only group, cannot send media",
            TextOnlyGroupLabel.contentDescription(true),
        )
    }

    @Test
    fun mediaAllowedRendersNothing() {
        assertNull(TextOnlyGroupLabel.metaSuffix(false))
        assertNull(TextOnlyGroupLabel.contentDescription(false))
    }
}
