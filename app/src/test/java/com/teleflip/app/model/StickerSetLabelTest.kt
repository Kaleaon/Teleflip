package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StickerSetLabelTest {
    @Test
    fun canSetShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can set sticker set",
            StickerSetLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can set the group sticker set",
            StickerSetLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun cannotSetOrUnknownRendersNothing() {
        assertNull(StickerSetLabel.metaSuffix(false).resolveForTest())
        assertNull(StickerSetLabel.contentDescription(false).resolveForTest())
    }
}
