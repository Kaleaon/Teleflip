package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoVideoCallsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(NoVideoCallsLabel.metaSuffix(false))
        assertNull(NoVideoCallsLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · no video calls",
            NoVideoCallsLabel.metaSuffix(true),
        )
        assertEquals(
            "no video calls",
            NoVideoCallsLabel.contentDescription(true),
        )
    }
}
