package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelPostLabelTest {
    @Test
    fun ordinaryMessageRendersNothing() {
        assertNull(ChannelPostLabel.metaSuffix(false))
        assertNull(ChannelPostLabel.contentDescription(false))
    }

    @Test
    fun channelPostIsNamed() {
        assertEquals(
            " \u00b7 channel post",
            ChannelPostLabel.metaSuffix(true),
        )
        assertEquals(
            "channel post",
            ChannelPostLabel.contentDescription(true),
        )
    }
}
