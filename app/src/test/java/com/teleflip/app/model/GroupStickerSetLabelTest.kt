package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupStickerSetLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenForm() {
        assertEquals(" · group sticker set", GroupStickerSetLabel.metaSuffix(true).resolveForTest())
        assertEquals("has a group sticker set", GroupStickerSetLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun absentRendersNothing() {
        assertNull(GroupStickerSetLabel.metaSuffix(false).resolveForTest())
        assertNull(GroupStickerSetLabel.contentDescription(false).resolveForTest())
    }
}
