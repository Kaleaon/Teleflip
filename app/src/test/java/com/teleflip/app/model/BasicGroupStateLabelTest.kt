package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BasicGroupStateLabelTest {
    @Test
    fun inactiveAndUpgradedGroupsShowSuffixAndSpokenHint() {
        assertEquals(1, BasicGroupStateLabel.stateOf(false, 0L))
        assertEquals(2, BasicGroupStateLabel.stateOf(false, 42L))
        assertEquals(2, BasicGroupStateLabel.stateOf(true, 42L))
        assertEquals(
            " · inactive group",
            BasicGroupStateLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            " · upgraded to supergroup",
            BasicGroupStateLabel.metaSuffix(2).resolveForTest(),
        )
        assertEquals(
            "inactive group",
            BasicGroupStateLabel.contentDescription(1).resolveForTest(),
        )
        assertEquals(
            "group upgraded to a supergroup",
            BasicGroupStateLabel.contentDescription(2).resolveForTest(),
        )
    }

    @Test
    fun activeGroupRendersNothing() {
        assertEquals(0, BasicGroupStateLabel.stateOf(true, 0L))
        assertNull(BasicGroupStateLabel.metaSuffix(0).resolveForTest())
        assertNull(BasicGroupStateLabel.contentDescription(0).resolveForTest())
        assertNull(BasicGroupStateLabel.metaSuffix(3).resolveForTest())
        assertNull(BasicGroupStateLabel.contentDescription(-1).resolveForTest())
    }
}
