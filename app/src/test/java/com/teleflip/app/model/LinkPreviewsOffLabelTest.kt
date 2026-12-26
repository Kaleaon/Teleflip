package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPreviewsOffLabelTest {
    @Test
    fun linkPreviewsOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no link previews",
            LinkPreviewsOffLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "link previews are turned off in this group",
            LinkPreviewsOffLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun linkPreviewsAllowedRendersNothing() {
        assertNull(LinkPreviewsOffLabel.metaSuffix(false).resolveForTest())
        assertNull(LinkPreviewsOffLabel.contentDescription(false).resolveForTest())
    }
}
