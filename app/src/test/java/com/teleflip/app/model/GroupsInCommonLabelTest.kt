package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupsInCommonLabelTest {
    @Test
    fun sharedGroupsShowSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 1 group in common",
            GroupsInCommonLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "3 groups in common",
            GroupsInCommonLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun noSharedGroupsRendersNothing() {
        assertNull(GroupsInCommonLabel.metaSuffix(0).resolveForTest())
        assertNull(GroupsInCommonLabel.contentDescription(0).resolveForTest())
        assertNull(GroupsInCommonLabel.metaSuffix(-1).resolveForTest())
    }
}
