package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateForwardsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PrivateForwardsLabel.metaSuffix(false).resolveForTest())
        assertNull(PrivateForwardsLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · private forwards",
            PrivateForwardsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "forwards from them are private",
            PrivateForwardsLabel.contentDescription(true).resolveForTest(),
        )
    }
}
