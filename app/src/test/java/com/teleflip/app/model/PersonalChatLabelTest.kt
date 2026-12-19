package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalChatLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · has personal chat",
            PersonalChatLabel.metaSuffix(true),
        )
        assertEquals(
            "has a personal chat",
            PersonalChatLabel.contentDescription(true),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(PersonalChatLabel.metaSuffix(false))
        assertNull(PersonalChatLabel.contentDescription(false))
    }
}
