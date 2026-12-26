package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultSilentLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(DefaultSilentLabel.metaSuffix(false).resolveForTest())
        assertNull(DefaultSilentLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun silentChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · silent by default",
            DefaultSilentLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "notifications off by default",
            DefaultSilentLabel.contentDescription(true).resolveForTest(),
        )
    }
}
