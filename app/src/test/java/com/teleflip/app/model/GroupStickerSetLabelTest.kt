package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupStickerSetLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenForm() {
        assertEquals(" · group sticker set", GroupStickerSetLabel.metaSuffix(true))
        assertEquals("has a group sticker set", GroupStickerSetLabel.contentDescription(true))
    }

    @Test
    fun absentRendersNothing() {
        assertNull(GroupStickerSetLabel.metaSuffix(false))
        assertNull(GroupStickerSetLabel.contentDescription(false))
    }
}
