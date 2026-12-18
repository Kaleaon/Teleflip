package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShowMessageSenderLabelTest {
    @Test
    fun namedGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 sender names",
            ShowMessageSenderLabel.metaSuffix(true),
        )
        assertEquals(
            "sender names shown",
            ShowMessageSenderLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(ShowMessageSenderLabel.metaSuffix(false))
        assertNull(ShowMessageSenderLabel.contentDescription(false))
    }
}
