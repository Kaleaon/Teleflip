package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultSilentLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(DefaultSilentLabel.metaSuffix(false))
        assertNull(DefaultSilentLabel.contentDescription(false))
    }

    @Test
    fun silentChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · silent by default",
            DefaultSilentLabel.metaSuffix(true),
        )
        assertEquals(
            "notifications off by default",
            DefaultSilentLabel.contentDescription(true),
        )
    }
}
