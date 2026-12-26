package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShowMessageSenderLabelTest {
    @Test
    fun namedGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 sender names",
            ShowMessageSenderLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "sender names shown",
            ShowMessageSenderLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(ShowMessageSenderLabel.metaSuffix(false).resolveForTest())
        assertNull(ShowMessageSenderLabel.contentDescription(false).resolveForTest())
    }
}
