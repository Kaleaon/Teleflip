package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityLabelTest {
    @Test
    fun inCommunityShowsSuffixAndSpokenHint() {
        assertEquals(
            " · in community",
            CommunityLabel.metaSuffix(true),
        )
        assertEquals(
            "in community",
            CommunityLabel.contentDescription(true),
        )
    }

    @Test
    fun standaloneOrUnknownRendersNothing() {
        assertNull(CommunityLabel.metaSuffix(false))
        assertNull(CommunityLabel.contentDescription(false))
    }
}
