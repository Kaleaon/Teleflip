package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyKeyboardLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(ReplyKeyboardLabel.metaSuffix(false).resolveForTest())
        assertNull(ReplyKeyboardLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · reply keyboard",
            ReplyKeyboardLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has reply keyboard",
            ReplyKeyboardLabel.contentDescription(true).resolveForTest(),
        )
    }
}
