package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberCountLabelTest {
    @Test
    fun sizedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 42 members",
            MemberCountLabel.metaSuffix(42).resolveForTest(),
        )
        assertEquals(
            "42 members",
            MemberCountLabel.contentDescription(42).resolveForTest(),
        )
        assertEquals("1 member", MemberCountLabel.contentDescription(1).resolveForTest())
    }

    @Test
    fun unknownSizeRendersNothing() {
        assertNull(MemberCountLabel.metaSuffix(0).resolveForTest())
        assertNull(MemberCountLabel.contentDescription(0).resolveForTest())
        assertNull(MemberCountLabel.metaSuffix(-1).resolveForTest())
        assertNull(MemberCountLabel.contentDescription(-1).resolveForTest())
    }
}
