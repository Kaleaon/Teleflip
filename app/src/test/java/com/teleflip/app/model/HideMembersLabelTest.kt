package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HideMembersLabelTest {
    @Test
    fun canHideShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can hide members",
            HideMembersLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can hide the member list",
            HideMembersLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun cannotHideOrUnknownRendersNothing() {
        assertNull(HideMembersLabel.metaSuffix(false).resolveForTest())
        assertNull(HideMembersLabel.contentDescription(false).resolveForTest())
    }
}
