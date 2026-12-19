package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomEmojiStickerSetLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CustomEmojiStickerSetLabel.metaSuffix(false))
        assertNull(CustomEmojiStickerSetLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · custom emoji set",
            CustomEmojiStickerSetLabel.metaSuffix(true),
        )
        assertEquals(
            "has a custom emoji sticker set",
            CustomEmojiStickerSetLabel.contentDescription(true),
        )
    }
}
