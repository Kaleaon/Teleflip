package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecretChatOriginLabelTest {
    @Test
    fun outboundAndInboundShowSuffixAndSpokenHint() {
        assertEquals(SecretChatOriginLabel.STARTED_BY_YOU, SecretChatOriginLabel.originOf(true))
        assertEquals(SecretChatOriginLabel.STARTED_BY_THEM, SecretChatOriginLabel.originOf(false))
        assertEquals(" \u00b7 secret chat started by you", SecretChatOriginLabel.metaSuffix(1))
        assertEquals(" \u00b7 secret chat started by them", SecretChatOriginLabel.metaSuffix(2))
        assertEquals("secret chat started by you", SecretChatOriginLabel.contentDescription(1))
        assertEquals("secret chat started by them", SecretChatOriginLabel.contentDescription(2))
    }

    @Test
    fun unknownRendersNothing() {
        assertNull(SecretChatOriginLabel.metaSuffix(0))
        assertNull(SecretChatOriginLabel.contentDescription(0))
        assertNull(SecretChatOriginLabel.metaSuffix(99))
        assertNull(SecretChatOriginLabel.contentDescription(99))
    }
}
