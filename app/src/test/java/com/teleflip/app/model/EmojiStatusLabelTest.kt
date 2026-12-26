package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiStatusLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(EmojiStatusLabel.metaSuffix(false).resolveForTest())
        assertNull(EmojiStatusLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · emoji status",
            EmojiStatusLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has emoji status",
            EmojiStatusLabel.contentDescription(true).resolveForTest(),
        )
    }
}
