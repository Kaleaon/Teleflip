package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BroadcastGroupLabelTest {
    @Test
    fun broadcastGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 broadcast group",
            BroadcastGroupLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "broadcast group",
            BroadcastGroupLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(BroadcastGroupLabel.metaSuffix(false).resolveForTest())
        assertNull(BroadcastGroupLabel.contentDescription(false).resolveForTest())
    }
}
