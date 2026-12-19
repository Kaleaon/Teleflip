package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateCallsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PrivateCallsLabel.metaSuffix(false))
        assertNull(PrivateCallsLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · private calls",
            PrivateCallsLabel.metaSuffix(true),
        )
        assertEquals(
            "their calls are private",
            PrivateCallsLabel.contentDescription(true),
        )
    }
}
