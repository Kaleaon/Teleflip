package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityLabelTest {
    @Test
    fun inCommunityShowsSuffixAndSpokenHint() {
        assertEquals(
            " · in community",
            CommunityLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "in community",
            CommunityLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun standaloneOrUnknownRendersNothing() {
        assertNull(CommunityLabel.metaSuffix(false).resolveForTest())
        assertNull(CommunityLabel.contentDescription(false).resolveForTest())
    }
}
