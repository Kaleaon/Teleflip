package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryPosterHiddenLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(StoryPosterHiddenLabel.metaSuffix(false).resolveForTest())
        assertNull(StoryPosterHiddenLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun hiddenRendersSuffixAndSpokenForm() {
        assertEquals(
            " · story poster hidden",
            StoryPosterHiddenLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "story posters are hidden",
            StoryPosterHiddenLabel.contentDescription(true).resolveForTest(),
        )
    }
}
