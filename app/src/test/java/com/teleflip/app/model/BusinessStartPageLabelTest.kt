package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessStartPageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessStartPageLabel.metaSuffix(false).resolveForTest())
        assertNull(BusinessStartPageLabel.contentDescription(false).resolveForTest())
        assertNull(BusinessStartPageLabel.stickerMetaSuffix(false).resolveForTest())
        assertNull(BusinessStartPageLabel.stickerContentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business start page",
            BusinessStartPageLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "business start page",
            BusinessStartPageLabel.contentDescription(true).resolveForTest(),
        )
        assertEquals(
            " \u00b7 start page sticker",
            BusinessStartPageLabel.stickerMetaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "start page sticker",
            BusinessStartPageLabel.stickerContentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun titleShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 start page title: Welcome to the bakery",
            BusinessStartPageLabel.titleMetaSuffix("Welcome to the bakery").resolveForTest(),
        )
        assertEquals(
            "start page title: Welcome to the bakery",
            BusinessStartPageLabel.titleContentDescription("  Welcome to the bakery  ").resolveForTest(),
        )
        assertEquals(
            " \u00b7 start page message: Fresh bread daily",
            BusinessStartPageLabel.messageMetaSuffix("Fresh bread daily").resolveForTest(),
        )
        assertEquals(
            "start page message: Fresh bread daily",
            BusinessStartPageLabel.messageContentDescription("  Fresh bread daily  ").resolveForTest(),
        )
    }

    @Test
    fun blankTitleRendersNothing() {
        assertEquals("", BusinessStartPageLabel.normalize(null))
        assertEquals("Welcome home", BusinessStartPageLabel.normalize(" Welcome\n  home "))
        assertNull(BusinessStartPageLabel.titleMetaSuffix("").resolveForTest())
        assertNull(BusinessStartPageLabel.titleContentDescription("   ").resolveForTest())
        assertNull(BusinessStartPageLabel.messageMetaSuffix("").resolveForTest())
        assertNull(BusinessStartPageLabel.messageContentDescription("   ").resolveForTest())
    }
}
