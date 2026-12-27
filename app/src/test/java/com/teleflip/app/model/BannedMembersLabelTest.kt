package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BannedMembersLabelTest {
    @Test
    fun bannedMembersShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 banned member",
            BannedMembersLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "3 banned members",
            BannedMembersLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun noneBannedRendersNothing() {
        assertNull(BannedMembersLabel.metaSuffix(0).resolveForTest())
        assertNull(BannedMembersLabel.contentDescription(0).resolveForTest())
        assertNull(BannedMembersLabel.metaSuffix(-1).resolveForTest())
    }
}
