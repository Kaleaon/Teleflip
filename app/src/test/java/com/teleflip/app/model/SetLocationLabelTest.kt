package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetLocationLabelTest {
    @Test
    fun canSetShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can set location",
            SetLocationLabel.metaSuffix(true),
        )
        assertEquals(
            "you can set the group location",
            SetLocationLabel.contentDescription(true),
        )
    }

    @Test
    fun cannotSetOrUnknownRendersNothing() {
        assertNull(SetLocationLabel.metaSuffix(false))
        assertNull(SetLocationLabel.contentDescription(false))
    }
}
