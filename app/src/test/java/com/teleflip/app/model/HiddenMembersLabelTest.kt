package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenMembersLabelTest {
    @Test
    fun hiddenMembersShowSuffixAndSpokenHint() {
        assertEquals(" \u00b7 members hidden", HiddenMembersLabel.metaSuffix(true))
        assertEquals(
            "member list hidden",
            HiddenMembersLabel.contentDescription(true),
        )
    }

    @Test
    fun visibleMembersRenderNothing() {
        assertNull(HiddenMembersLabel.metaSuffix(false))
        assertNull(HiddenMembersLabel.contentDescription(false))
    }
}
