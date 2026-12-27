package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictedMembersLabelTest {
    @Test
    fun restrictedMembersShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 restricted member",
            RestrictedMembersLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "3 restricted members",
            RestrictedMembersLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun noneRestrictedRendersNothing() {
        assertNull(RestrictedMembersLabel.metaSuffix(0).resolveForTest())
        assertNull(RestrictedMembersLabel.contentDescription(0).resolveForTest())
        assertNull(RestrictedMembersLabel.metaSuffix(-1).resolveForTest())
    }
}
