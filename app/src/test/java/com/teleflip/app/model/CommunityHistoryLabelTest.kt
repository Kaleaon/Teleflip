package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityHistoryLabelTest {
    @Test
    fun hiddenHistoryShowsSuffixAndSpokenHint() {
        assertEquals(
            " · community history hidden",
            CommunityHistoryLabel.metaSuffix(true),
        )
        assertEquals(
            "community history hidden",
            CommunityHistoryLabel.contentDescription(true),
        )
    }

    @Test
    fun viewableOrUnknownRendersNothing() {
        assertNull(CommunityHistoryLabel.metaSuffix(false))
        assertNull(CommunityHistoryLabel.contentDescription(false))
    }
}
