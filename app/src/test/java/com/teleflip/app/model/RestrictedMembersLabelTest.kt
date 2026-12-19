package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictedMembersLabelTest {
    @Test
    fun restrictedMembersShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 restricted member",
            RestrictedMembersLabel.metaSuffix(1),
        )
        assertEquals(
            "3 restricted members",
            RestrictedMembersLabel.contentDescription(3),
        )
    }

    @Test
    fun noneRestrictedRendersNothing() {
        assertNull(RestrictedMembersLabel.metaSuffix(0))
        assertNull(RestrictedMembersLabel.contentDescription(0))
        assertNull(RestrictedMembersLabel.metaSuffix(-1))
    }
}
