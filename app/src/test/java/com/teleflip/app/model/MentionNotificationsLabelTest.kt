package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionNotificationsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(MentionNotificationsLabel.metaSuffix(false))
        assertNull(MentionNotificationsLabel.contentDescription(false))
    }

    @Test
    fun disabledRendersSuffixAndSpokenForm() {
        assertEquals(
            " · mention alerts off",
            MentionNotificationsLabel.metaSuffix(true),
        )
        assertEquals(
            "mention notifications are off",
            MentionNotificationsLabel.contentDescription(true),
        )
    }
}
