package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryPosterHiddenLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(StoryPosterHiddenLabel.metaSuffix(false))
        assertNull(StoryPosterHiddenLabel.contentDescription(false))
    }

    @Test
    fun hiddenRendersSuffixAndSpokenForm() {
        assertEquals(
            " · story poster hidden",
            StoryPosterHiddenLabel.metaSuffix(true),
        )
        assertEquals(
            "story posters are hidden",
            StoryPosterHiddenLabel.contentDescription(true),
        )
    }
}
