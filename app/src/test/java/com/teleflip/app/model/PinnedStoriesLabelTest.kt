package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinnedStoriesLabelTest {
    @Test
    fun pinnedStoriesShowsSuffixAndSpokenHint() {
        assertEquals(
            " · pinned stories",
            PinnedStoriesLabel.metaSuffix(true),
        )
        assertEquals(
            "has pinned stories",
            PinnedStoriesLabel.contentDescription(true),
        )
    }

    @Test
    fun noPinnedStoriesRendersNothing() {
        assertNull(PinnedStoriesLabel.metaSuffix(false))
        assertNull(PinnedStoriesLabel.contentDescription(false))
    }
}
