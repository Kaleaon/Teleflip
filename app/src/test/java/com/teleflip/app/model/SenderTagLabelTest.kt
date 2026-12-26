package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SenderTagLabelTest {
    @Test
    fun blankTagRendersNothing() {
        assertNull(SenderTagLabel.senderSuffix("", "Jane").resolveForTest())
        assertNull(SenderTagLabel.senderSuffix("   ", "Jane").resolveForTest())
        assertNull(SenderTagLabel.contentDescription("", "Jane").resolveForTest())
    }

    @Test
    fun tagRendersOnSenderLineAndSpokenForm() {
        assertEquals(
            " · Moderator",
            SenderTagLabel.senderSuffix("Moderator", "Jane").resolveForTest(),
        )
        assertEquals(
            "sender tagged Moderator",
            SenderTagLabel.contentDescription("Moderator", "Jane").resolveForTest(),
        )
    }

    @Test
    fun tagIsTrimmed() {
        assertEquals(
            " · Moderator",
            SenderTagLabel.senderSuffix("  Moderator  ", "Jane").resolveForTest(),
        )
    }

    @Test
    fun tagRepeatingSenderNameIsSuppressed() {
        assertNull(SenderTagLabel.senderSuffix("Jane", "Jane").resolveForTest())
        assertNull(SenderTagLabel.senderSuffix("jane", "Jane").resolveForTest())
        assertNull(SenderTagLabel.contentDescription("Jane", " Jane ").resolveForTest())
    }
}
