package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewAsTopicsLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(ViewAsTopicsLabel.metaSuffix(false).resolveForTest())
        assertNull(ViewAsTopicsLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun topicsChatRendersSuffixAndSpokenForm() {
        assertEquals(" · topics", ViewAsTopicsLabel.metaSuffix(true).resolveForTest())
        assertEquals(
            "viewed as topics",
            ViewAsTopicsLabel.contentDescription(true).resolveForTest(),
        )
    }
}
