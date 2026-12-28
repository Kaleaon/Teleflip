package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessInfoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessInfoLabel.metaSuffix(false).resolveForTest())
        assertNull(BusinessInfoLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun maskPacksInfoStartPageAndSticker() {
        assertEquals(0, BusinessInfoLabel.stateOf(false, false, false))
        assertEquals(0, BusinessInfoLabel.stateOf(false, true, true))
        assertEquals(1, BusinessInfoLabel.stateOf(true, false, true))
        assertEquals(3, BusinessInfoLabel.stateOf(true, true, false))
        assertEquals(7, BusinessInfoLabel.stateOf(true, true, true))
        assertEquals(
            listOf(false, false, false),
            listOf(BusinessInfoLabel.hasInfoOf(0), BusinessInfoLabel.hasStartPageOf(0), BusinessInfoLabel.hasStartPageStickerOf(0)),
        )
        assertEquals(
            listOf(true, false, false),
            listOf(BusinessInfoLabel.hasInfoOf(1), BusinessInfoLabel.hasStartPageOf(1), BusinessInfoLabel.hasStartPageStickerOf(1)),
        )
        assertEquals(
            listOf(true, true, false),
            listOf(BusinessInfoLabel.hasInfoOf(3), BusinessInfoLabel.hasStartPageOf(3), BusinessInfoLabel.hasStartPageStickerOf(3)),
        )
        assertEquals(
            listOf(true, true, true),
            listOf(BusinessInfoLabel.hasInfoOf(7), BusinessInfoLabel.hasStartPageOf(7), BusinessInfoLabel.hasStartPageStickerOf(7)),
        )
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business info",
            BusinessInfoLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "business info",
            BusinessInfoLabel.contentDescription(true).resolveForTest(),
        )
    }
}
