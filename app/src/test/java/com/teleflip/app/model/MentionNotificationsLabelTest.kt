package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionNotificationsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(MentionNotificationsLabel.metaSuffix(false).resolveForTest())
        assertNull(MentionNotificationsLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun disabledRendersSuffixAndSpokenForm() {
        assertEquals(
            " · mention alerts off",
            MentionNotificationsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "mention notifications are off",
            MentionNotificationsLabel.contentDescription(true).resolveForTest(),
        )
    }
}
