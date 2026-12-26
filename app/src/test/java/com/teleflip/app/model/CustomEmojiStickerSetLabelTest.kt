package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomEmojiStickerSetLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CustomEmojiStickerSetLabel.metaSuffix(false).resolveForTest())
        assertNull(CustomEmojiStickerSetLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · custom emoji set",
            CustomEmojiStickerSetLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has a custom emoji sticker set",
            CustomEmojiStickerSetLabel.contentDescription(true).resolveForTest(),
        )
    }
}
