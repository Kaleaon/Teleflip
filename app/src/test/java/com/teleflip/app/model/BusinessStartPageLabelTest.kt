package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessStartPageLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessStartPageLabel.metaSuffix(false))
        assertNull(BusinessStartPageLabel.contentDescription(false))
        assertNull(BusinessStartPageLabel.stickerMetaSuffix(false))
        assertNull(BusinessStartPageLabel.stickerContentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business start page",
            BusinessStartPageLabel.metaSuffix(true),
        )
        assertEquals(
            "business start page",
            BusinessStartPageLabel.contentDescription(true),
        )
        assertEquals(
            " \u00b7 start page sticker",
            BusinessStartPageLabel.stickerMetaSuffix(true),
        )
        assertEquals(
            "start page sticker",
            BusinessStartPageLabel.stickerContentDescription(true),
        )
    }

    @Test
    fun titleShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 start page title: Welcome to the bakery",
            BusinessStartPageLabel.titleMetaSuffix("Welcome to the bakery"),
        )
        assertEquals(
            "start page title: Welcome to the bakery",
            BusinessStartPageLabel.titleContentDescription("  Welcome to the bakery  "),
        )
        assertEquals(
            " \u00b7 start page message: Fresh bread daily",
            BusinessStartPageLabel.messageMetaSuffix("Fresh bread daily"),
        )
        assertEquals(
            "start page message: Fresh bread daily",
            BusinessStartPageLabel.messageContentDescription("  Fresh bread daily  "),
        )
    }

    @Test
    fun blankTitleRendersNothing() {
        assertEquals("", BusinessStartPageLabel.normalize(null))
        assertEquals("Welcome home", BusinessStartPageLabel.normalize(" Welcome\n  home "))
        assertNull(BusinessStartPageLabel.titleMetaSuffix(""))
        assertNull(BusinessStartPageLabel.titleContentDescription("   "))
        assertNull(BusinessStartPageLabel.messageMetaSuffix(""))
        assertNull(BusinessStartPageLabel.messageContentDescription("   "))
    }
}
