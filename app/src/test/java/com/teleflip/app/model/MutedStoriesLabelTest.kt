package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MutedStoriesLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(MutedStoriesLabel.metaSuffix(false).resolveForTest())
        assertNull(MutedStoriesLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun mutedRendersSuffixAndSpokenForm() {
        assertEquals(
            " · stories muted",
            MutedStoriesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "story notifications are muted",
            MutedStoriesLabel.contentDescription(true).resolveForTest(),
        )
    }
}
