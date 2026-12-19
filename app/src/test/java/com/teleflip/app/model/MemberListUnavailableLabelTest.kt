package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberListUnavailableLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(MemberListUnavailableLabel.metaSuffix(false))
        assertNull(MemberListUnavailableLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " \u00b7 member list unavailable",
            MemberListUnavailableLabel.metaSuffix(true),
        )
        assertEquals(
            "member list unavailable",
            MemberListUnavailableLabel.contentDescription(true),
        )
    }
}
