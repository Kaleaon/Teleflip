package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretChatLayerLabelTest {
    @Test
    fun knownLayerShowsSuffixAndSpokenHint() {
        assertEquals(" · secret chat layer 144", SecretChatLayerLabel.metaSuffix(144))
        assertEquals("secret chat layer 144", SecretChatLayerLabel.contentDescription(144))
    }

    @Test
    fun unknownRendersNothing() {
        assertNull(SecretChatLayerLabel.metaSuffix(0))
        assertNull(SecretChatLayerLabel.contentDescription(0))
        assertNull(SecretChatLayerLabel.metaSuffix(-1))
        assertNull(SecretChatLayerLabel.contentDescription(-1))
    }
}
