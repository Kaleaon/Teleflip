package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinnedNotificationsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PinnedNotificationsLabel.metaSuffix(false))
        assertNull(PinnedNotificationsLabel.contentDescription(false))
    }

    @Test
    fun disabledRendersSuffixAndSpokenForm() {
        assertEquals(
            " · pinned alerts off",
            PinnedNotificationsLabel.metaSuffix(true),
        )
        assertEquals(
            "pinned message notifications are off",
            PinnedNotificationsLabel.contentDescription(true),
        )
    }
}
