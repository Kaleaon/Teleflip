package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberListUnavailableLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(MemberListUnavailableLabel.metaSuffix(false).resolveForTest())
        assertNull(MemberListUnavailableLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " \u00b7 member list unavailable",
            MemberListUnavailableLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "member list unavailable",
            MemberListUnavailableLabel.contentDescription(true).resolveForTest(),
        )
    }
}
