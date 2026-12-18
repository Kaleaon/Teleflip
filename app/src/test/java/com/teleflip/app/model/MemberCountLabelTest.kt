package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberCountLabelTest {
    @Test
    fun sizedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 42 members",
            MemberCountLabel.metaSuffix(42),
        )
        assertEquals(
            "42 members",
            MemberCountLabel.contentDescription(42),
        )
        assertEquals("1 member", MemberCountLabel.contentDescription(1))
    }

    @Test
    fun unknownSizeRendersNothing() {
        assertNull(MemberCountLabel.metaSuffix(0))
        assertNull(MemberCountLabel.contentDescription(0))
        assertNull(MemberCountLabel.metaSuffix(-1))
        assertNull(MemberCountLabel.contentDescription(-1))
    }
}
