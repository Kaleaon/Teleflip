package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalChatLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · has personal chat",
            PersonalChatLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has a personal chat",
            PersonalChatLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(PersonalChatLabel.metaSuffix(false).resolveForTest())
        assertNull(PersonalChatLabel.contentDescription(false).resolveForTest())
    }
}
