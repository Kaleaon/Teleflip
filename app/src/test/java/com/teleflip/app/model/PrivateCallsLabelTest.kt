package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateCallsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PrivateCallsLabel.metaSuffix(false).resolveForTest())
        assertNull(PrivateCallsLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · private calls",
            PrivateCallsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "their calls are private",
            PrivateCallsLabel.contentDescription(true).resolveForTest(),
        )
    }
}
