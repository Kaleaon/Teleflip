package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloseFriendLabelTest {
    @Test
    fun closeFriendShowsSuffixAndSpokenHint() {
        assertEquals(" \u00b7 close friend", CloseFriendLabel.metaSuffix(true).resolveForTest())
        assertEquals("close friend", CloseFriendLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun nonCloseFriendStaysSilent() {
        assertNull(CloseFriendLabel.metaSuffix(false).resolveForTest())
        assertNull(CloseFriendLabel.contentDescription(false).resolveForTest())
    }
}
