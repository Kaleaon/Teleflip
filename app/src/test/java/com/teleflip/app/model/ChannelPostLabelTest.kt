package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelPostLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(ChannelPostLabel.metaSuffix(false).resolveForTest())
        assertNull(ChannelPostLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun channelPostIsNamed() {
        assertEquals(
            " \u00b7 channel post",
            ChannelPostLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "channel post",
            ChannelPostLabel.contentDescription(true).resolveForTest(),
        )
    }
}
