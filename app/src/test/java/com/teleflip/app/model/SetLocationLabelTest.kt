package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetLocationLabelTest {
    @Test
    fun canSetShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can set location",
            SetLocationLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can set the group location",
            SetLocationLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun cannotSetOrUnknownRendersNothing() {
        assertNull(SetLocationLabel.metaSuffix(false).resolveForTest())
        assertNull(SetLocationLabel.contentDescription(false).resolveForTest())
    }
}
