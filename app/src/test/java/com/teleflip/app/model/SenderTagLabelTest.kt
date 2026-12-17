package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SenderTagLabelTest {
    @Test
    fun blankTagRendersNothing() {
        assertNull(SenderTagLabel.senderSuffix("", "Jane"))
        assertNull(SenderTagLabel.senderSuffix("   ", "Jane"))
        assertNull(SenderTagLabel.contentDescription("", "Jane"))
    }

    @Test
    fun tagRendersOnSenderLineAndSpokenForm() {
        assertEquals(
            " · Moderator",
            SenderTagLabel.senderSuffix("Moderator", "Jane"),
        )
        assertEquals(
            "sender tagged Moderator",
            SenderTagLabel.contentDescription("Moderator", "Jane"),
        )
    }

    @Test
    fun tagIsTrimmed() {
        assertEquals(
            " · Moderator",
            SenderTagLabel.senderSuffix("  Moderator  ", "Jane"),
        )
    }

    @Test
    fun tagRepeatingSenderNameIsSuppressed() {
        assertNull(SenderTagLabel.senderSuffix("Jane", "Jane"))
        assertNull(SenderTagLabel.senderSuffix("jane", "Jane"))
        assertNull(SenderTagLabel.contentDescription("Jane", " Jane "))
    }
}
