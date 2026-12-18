package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloseFriendLabelTest {
    @Test
    fun closeFriendShowsSuffixAndSpokenHint() {
        assertEquals(" \u00b7 close friend", CloseFriendLabel.metaSuffix(true))
        assertEquals("close friend", CloseFriendLabel.contentDescription(true))
    }

    @Test
    fun nonCloseFriendStaysSilent() {
        assertNull(CloseFriendLabel.metaSuffix(false))
        assertNull(CloseFriendLabel.contentDescription(false))
    }
}
