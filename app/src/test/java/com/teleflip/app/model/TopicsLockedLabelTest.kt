package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TopicsLockedLabelTest {
    @Test
    fun topicsLockedAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no new topics",
            TopicsLockedLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you cannot create new topics in this group",
            TopicsLockedLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun topicsAllowedRendersNothing() {
        assertNull(TopicsLockedLabel.metaSuffix(false).resolveForTest())
        assertNull(TopicsLockedLabel.contentDescription(false).resolveForTest())
    }
}
