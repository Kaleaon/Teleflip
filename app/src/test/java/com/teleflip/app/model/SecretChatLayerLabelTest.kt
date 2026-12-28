package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretChatLayerLabelTest {
    @Test
    fun knownLayerShowsSuffixAndSpokenHint() {
        assertEquals(" · secret chat layer 144", SecretChatLayerLabel.metaSuffix(144).resolveForTest())
        assertEquals("secret chat layer 144", SecretChatLayerLabel.contentDescription(144).resolveForTest())
    }

    @Test
    fun unknownRendersNothing() {
        assertNull(SecretChatLayerLabel.metaSuffix(0).resolveForTest())
        assertNull(SecretChatLayerLabel.contentDescription(0).resolveForTest())
        assertNull(SecretChatLayerLabel.metaSuffix(-1).resolveForTest())
        assertNull(SecretChatLayerLabel.contentDescription(-1).resolveForTest())
    }
}
