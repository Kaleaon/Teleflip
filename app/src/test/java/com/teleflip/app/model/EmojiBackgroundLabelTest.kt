package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiBackgroundLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(EmojiBackgroundLabel.metaSuffix(false))
        assertNull(EmojiBackgroundLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · emoji background",
            EmojiBackgroundLabel.metaSuffix(true),
        )
        assertEquals(
            "has emoji background",
            EmojiBackgroundLabel.contentDescription(true),
        )
    }
}
