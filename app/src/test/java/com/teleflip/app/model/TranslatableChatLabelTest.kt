package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslatableChatLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(TranslatableChatLabel.metaSuffix(false))
        assertNull(TranslatableChatLabel.contentDescription(false))
    }

    @Test
    fun translatableChatRendersSuffixAndSpokenForm() {
        assertEquals(" · translatable", TranslatableChatLabel.metaSuffix(true))
        assertEquals(
            "translatable",
            TranslatableChatLabel.contentDescription(true),
        )
    }
}
