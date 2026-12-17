package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewAsTopicsLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(ViewAsTopicsLabel.metaSuffix(false))
        assertNull(ViewAsTopicsLabel.contentDescription(false))
    }

    @Test
    fun topicsChatRendersSuffixAndSpokenForm() {
        assertEquals(" · topics", ViewAsTopicsLabel.metaSuffix(true))
        assertEquals(
            "viewed as topics",
            ViewAsTopicsLabel.contentDescription(true),
        )
    }
}
