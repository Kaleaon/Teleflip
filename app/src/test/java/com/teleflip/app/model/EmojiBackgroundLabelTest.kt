package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiBackgroundLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(EmojiBackgroundLabel.metaSuffix(false).resolveForTest())
        assertNull(EmojiBackgroundLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · emoji background",
            EmojiBackgroundLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has emoji background",
            EmojiBackgroundLabel.contentDescription(true).resolveForTest(),
        )
    }
}
