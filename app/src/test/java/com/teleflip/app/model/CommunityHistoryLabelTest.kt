package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityHistoryLabelTest {
    @Test
    fun hiddenHistoryShowsSuffixAndSpokenHint() {
        assertEquals(
            " · community history hidden",
            CommunityHistoryLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "community history hidden",
            CommunityHistoryLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun viewableOrUnknownRendersNothing() {
        assertNull(CommunityHistoryLabel.metaSuffix(false).resolveForTest())
        assertNull(CommunityHistoryLabel.contentDescription(false).resolveForTest())
    }
}
