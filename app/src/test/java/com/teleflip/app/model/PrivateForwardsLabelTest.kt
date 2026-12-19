package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateForwardsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PrivateForwardsLabel.metaSuffix(false))
        assertNull(PrivateForwardsLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · private forwards",
            PrivateForwardsLabel.metaSuffix(true),
        )
        assertEquals(
            "forwards from them are private",
            PrivateForwardsLabel.contentDescription(true),
        )
    }
}
