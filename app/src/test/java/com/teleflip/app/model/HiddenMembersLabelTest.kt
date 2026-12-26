package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenMembersLabelTest {
    @Test
    fun hiddenMembersShowSuffixAndSpokenHint() {
        assertEquals(" \u00b7 members hidden", HiddenMembersLabel.metaSuffix(true).resolveForTest())
        assertEquals(
            "member list hidden",
            HiddenMembersLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun visibleMembersRenderNothing() {
        assertNull(HiddenMembersLabel.metaSuffix(false).resolveForTest())
        assertNull(HiddenMembersLabel.contentDescription(false).resolveForTest())
    }
}
