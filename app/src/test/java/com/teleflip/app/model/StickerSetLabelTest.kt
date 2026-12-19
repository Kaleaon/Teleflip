package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StickerSetLabelTest {
    @Test
    fun canSetShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can set sticker set",
            StickerSetLabel.metaSuffix(true),
        )
        assertEquals(
            "you can set the group sticker set",
            StickerSetLabel.contentDescription(true),
        )
    }

    @Test
    fun cannotSetOrUnknownRendersNothing() {
        assertNull(StickerSetLabel.metaSuffix(false))
        assertNull(StickerSetLabel.contentDescription(false))
    }
}
